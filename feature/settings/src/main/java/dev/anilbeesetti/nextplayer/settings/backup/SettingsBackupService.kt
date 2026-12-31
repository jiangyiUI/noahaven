package dev.anilbeesetti.nextplayer.settings.backup

import android.content.Context
import android.net.Uri
import android.util.Base64
import dev.anilbeesetti.nextplayer.core.database.dao.BookDao
import dev.anilbeesetti.nextplayer.core.database.dao.BookPasswordDao
import dev.anilbeesetti.nextplayer.core.database.dao.ComicPasswordDao
import dev.anilbeesetti.nextplayer.core.database.dao.ComicProgressDao
import dev.anilbeesetti.nextplayer.core.database.dao.MediumStateDao
import dev.anilbeesetti.nextplayer.core.data.repository.NetworkConnectionRepository
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.media.index.BookFileIndex
import dev.anilbeesetti.nextplayer.core.media.network.keys.SshKeyStore
import dev.anilbeesetti.nextplayer.core.media.network.keys.isValidSshPrivateKey
import dev.anilbeesetti.nextplayer.core.model.NetworkAuthentication
import dev.anilbeesetti.nextplayer.core.model.NetworkConnection
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.feature.books.data.BookShelfBackupDataSource
import dev.anilbeesetti.nextplayer.feature.books.data.BooksPreferences
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.koin.core.annotation.Single

@Single
class SettingsBackupService(
    private val context: Context,
    private val preferencesRepository: PreferencesRepository,
    private val networkConnectionRepository: NetworkConnectionRepository,
    private val sshKeyStore: SshKeyStore,
    private val booksPreferences: BooksPreferences,
    private val bookShelfBackupDataSource: BookShelfBackupDataSource,
    private val mediumStateDao: MediumStateDao,
    private val comicProgressDao: ComicProgressDao,
    private val bookDao: BookDao,
    private val bookFileIndex: BookFileIndex,
    private val bookPasswordDao: BookPasswordDao,
    private val comicPasswordDao: ComicPasswordDao,
) {
    private val codec = SettingsBackupCodec(
        subtitleEncodings = context.resources.getStringArray(R.array.charsets_list).map {
            it.substringAfterLast("(", "")
                .substringBeforeLast(")")
        }.toSet(),
    )

    private val rowJson = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    // 扩展方法改名 putZipEntry，避开 ZipOutputStream 自带的 writeEntry(ZipEntry) 撞名

    private fun ZipOutputStream.putZipEntry(name: String, content: String) {
        putZipEntry(name, content.toByteArray(Charsets.UTF_8))
    }

    private fun ZipOutputStream.putZipEntry(name: String, content: ByteArray) {
        putNextEntry(ZipEntry(name))
        write(content)
        closeEntry()
    }

    // ---------- 新版 ZIP 导出 ----------

    suspend fun createSettingsBackupBytes(
        includeNetworkConnections: Boolean = true,
    ): ByteArray = withContext(Dispatchers.IO) {
        val prefs = preferencesRepository.applicationPreferences.value
        val playerPrefs = preferencesRepository.playerPreferences.value
        val connections = if (includeNetworkConnections) {
            networkConnectionRepository.getConnections().first()
        } else {
            null
        }
        val keys = connections.orEmpty().filter {
            it.authentication == NetworkAuthentication.SSH_KEY &&
                it.privateKeyFileName.isNotBlank()
        }.map { it.privateKeyFileName }.distinct().associateWith { fileName ->
            val file = sshKeyStore.resolve(fileName)
            require(file.length() in 1..MAX_KEY_BYTES.toLong())
            Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
        }

        val settingsJson = codec.encode(
            applicationPreferences = prefs,
            playerPreferences = playerPrefs,
            networkConnections = connections,
            sshKeys = keys,
            customThemes = booksPreferences.customThemes.first(),
            readerSettings = booksPreferences.settings.first().toBackup(),
            bookShelf = bookShelfBackupDataSource.exportBookShelf(),
        )

        val metaBytes = ByteArrayOutputStream().use { metaOut ->
            ZipOutputStream(metaOut).use { metaZip ->
                metaZip.putZipEntry("settings.json", settingsJson)
                metaZip.putZipEntry(
                    "media_state.json",
                    rowJson.encodeToString(mediumStateDao.getAllSync().map { it.toBackupRow() }),
                )
                metaZip.putZipEntry(
                    "comic_progress.json",
                    rowJson.encodeToString(comicProgressDao.getAll().map { it.toBackupRow() }),
                )
                metaZip.putZipEntry(
                    "book_progress.json",
                    rowJson.encodeToString(bookDao.getAll().map { it.toBackupRow() }),
                )
                metaZip.putZipEntry(
                    "book_password.json",
                    rowJson.encodeToString(bookPasswordDao.getAll().map { it.toBackupRow() }),
                )
                metaZip.putZipEntry(
                    "comic_password.json",
                    rowJson.encodeToString(comicPasswordDao.getAll().map { it.toBackupRow() }),
                )
            }
            metaOut.toByteArray()
        }

        val manifestJson = rowJson.encodeToString(
            BackupManifest(
                createdAt = java.time.Instant.now().toString(),
                dataTypes = listOf("metadata"),
                fileCounts = mapOf("metadata" to 1),
            ),
        )

        ByteArrayOutputStream().use { outerOut ->
            ZipOutputStream(outerOut).use { outerZip ->
                outerZip.putZipEntry(BackupFilenames.MANIFEST, manifestJson)
                outerZip.putZipEntry(BackupFilenames.METADATA, metaBytes)
            }
            outerOut.toByteArray()
        }.also { outerBytes ->
            require(outerBytes.size <= MAX_BACKUP_BYTES)
        }
    }

    suspend fun exportZipBackup(uri: Uri, includeNetworkConnections: Boolean) {
        val outerBytes = createSettingsBackupBytes(includeNetworkConnections)
        withContext(Dispatchers.IO) {
            checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use {
                it.write(outerBytes)
            }
        }
    }

    // ---------- 新版 ZIP 导入 ----------

    suspend fun importZipBackup(content: ByteArray) = withContext(Dispatchers.IO) {
        val outerEntries = tryCollectZipEntries(content)
        if (outerEntries == null) {
            // 不是 ZIP：回退旧版 JSON 导入
            importLegacyJson(content.decodeToString())
            return@withContext
        }

        val manifestBytes = outerEntries[BackupFilenames.MANIFEST]
            ?: throw IllegalArgumentException("备份缺少 manifest.json")
        val manifest = runCatching {
            rowJson.decodeFromString<BackupManifest>(manifestBytes.decodeToString())
        }.getOrElse { throw IllegalArgumentException("manifest.json 解析失败: ${it.message}") }

        val metaBytes = outerEntries[BackupFilenames.METADATA]
            ?: throw IllegalArgumentException("备份缺少 metadata.zip")
        val metaEntries = tryCollectZipEntries(metaBytes)
            ?: throw IllegalArgumentException("metadata.zip 解析失败")

        // settings.json 存在则走旧版设置导入
        metaEntries["settings.json"]?.let { importLegacyJson(it.decodeToString()) }

        // 进度表逐个 upsert
        importTableIfPresent<MediumStateRow>(metaEntries, "media_state.json") { rows ->
            mediumStateDao.upsertAll(rows.map { it.toEntity() })
        }
        importTableIfPresent<ComicProgressRow>(metaEntries, "comic_progress.json") { rows ->
            rows.forEach { comicProgressDao.upsert(it.toEntity()) }
        }
        importTableIfPresent<BookProgressRow>(metaEntries, "book_progress.json") { rows ->
            bookDao.upsertProgressPreservingMetadata(rows.map { it.toEntity() })
        }
        importTableIfPresent<BookPasswordRow>(metaEntries, "book_password.json") { rows ->
            bookPasswordDao.upsertAll(rows.map { it.toEntity() })
        }
        importTableIfPresent<ComicPasswordRow>(metaEntries, "comic_password.json") { rows ->
            comicPasswordDao.upsertAll(rows.map { it.toEntity() })
        }

        // Room 进度已变，但 BookFileIndex 的内存缓存不会观察 DAO；显式同步后再提示成功。
        if (metaEntries.containsKey("book_progress.json")) {
            bookFileIndex.reloadProgressFromDatabase()
        }
    }

    private suspend inline fun <reified T> importTableIfPresent(
        entries: Map<String, ByteArray>,
        filename: String,
        noinline block: suspend (List<T>) -> Unit,
    ) {
        val bytes = entries[filename] ?: return
        val rows = try {
            rowJson.decodeFromString<List<T>>(bytes.decodeToString())
        } catch (e: Exception) {
            throw IllegalArgumentException("备份表 $filename 解析失败: ${e.message}", e)
        }
        // 空表无需写库；非空表的数据库异常必须抛出，不能静默跳过还提示导入成功。
        if (rows.isNotEmpty()) block(rows)
    }

    private fun tryCollectZipEntries(content: ByteArray): Map<String, ByteArray>? {
        return try {
            collectZipEntries(content)
        } catch (e: ZipQuotaExceededException) {
            throw e
        } catch (_: Exception) {
            // 不是合法 ZIP（例如旧版 JSON 备份）由调用方回退；损坏 ZIP 会在后续校验中报无效。
            null
        }
    }

    private fun collectZipEntries(content: ByteArray): Map<String, ByteArray> {
        val result = mutableMapOf<String, ByteArray>()
        var totalBytes = 0L
        var entryCount = 0
        ZipInputStream(content.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entryCount >= MAX_ZIP_ENTRY_COUNT) {
                    throw ZipQuotaExceededException("ZIP 条目数量超过 $MAX_ZIP_ENTRY_COUNT")
                }
                entryCount++
                if (!entry.isDirectory) {
                    if (entry.size > MAX_UNCOMPRESSED_TOTAL_BYTES) {
                        throw ZipQuotaExceededException("ZIP 条目 ${entry.name} 过大")
                    }
                    val buffer = ByteArrayOutputStream()
                    val tmp = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val n = zip.read(tmp)
                        if (n < 0) break
                        if (n == 0) continue
                        totalBytes += n.toLong()
                        if (totalBytes > MAX_UNCOMPRESSED_TOTAL_BYTES) {
                            throw ZipQuotaExceededException("ZIP 解压总大小超过 $MAX_UNCOMPRESSED_TOTAL_BYTES")
                        }
                        buffer.write(tmp, 0, n)
                    }
                    result[entry.name] = buffer.toByteArray()
                }
                zip.closeEntry()
            }
        }
        return result
    }

    private class ZipQuotaExceededException(message: String) : Exception(message)

    suspend fun readSettings(uri: Uri): BackupPreview = withContext(Dispatchers.IO) {
        val content = checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(output.size() + count <= MAX_BACKUP_BYTES)
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        val isZip = content.size >= 4 && content[0].toInt() == 0x50.toByte().toInt() &&
            content[1].toInt() == 0x4B.toByte().toInt()
        val text = if (isZip) {
            zipPreview(content)
        } else {
            content.decodeToString().removePrefix("\uFEFF").also { codec.parse(it) }
        }
        BackupPreview(text = text, rawBytes = content)
    }

    data class BackupPreview(val text: String, val rawBytes: ByteArray) {
        override fun equals(other: Any?): Boolean = other is BackupPreview && text == other.text && rawBytes.contentEquals(other.rawBytes)
        override fun hashCode(): Int = text.hashCode() * 31 + rawBytes.contentHashCode()
    }

    private fun zipPreview(content: ByteArray): String {
        val entries = tryCollectZipEntries(content) ?: return "无效的备份文件"
        val manifest = entries[BackupFilenames.MANIFEST]?.let {
            runCatching { rowJson.decodeFromString<BackupManifest>(it.decodeToString()) }.getOrNull()
        }
        val metaEntries = entries[BackupFilenames.METADATA]?.let { tryCollectZipEntries(it) }
        val parts = mutableListOf<String>()
        metaEntries?.forEach { (name, bytes) -> parts += "• $name (${bytes.size} bytes)" }
        return buildString {
            append("NextPlayer ZIP 备份 v").append(manifest?.version ?: "?").append('\n')
            append("创建时间: ").append(manifest?.createdAt ?: "unknown").append('\n')
            append("包含数据:\n")
            parts.forEach { appendLine(it) }
        }
    }

    private suspend fun importLegacyJson(content: String) = withContext(Dispatchers.IO) {
        val existingConnections = networkConnectionRepository.getConnections().first()
        val imported = codec.decode(
            content = codec.parse(content),
            applicationPreferences = preferencesRepository.applicationPreferences.value,
            playerPreferences = preferencesRepository.playerPreferences.value,
            networkConnections = existingConnections,
        )
        imported.networkConnections.orEmpty().forEach { connection ->
            importConnection(connection, imported.sshKeys, existingConnections)
        }
        preferencesRepository.updateApplicationPreferences { imported.applicationPreferences }
        preferencesRepository.updatePlayerPreferences { imported.playerPreferences }
        imported.customThemes.forEach { booksPreferences.saveCustomTheme(it) }
        imported.readerSettings?.let { backup ->
            val currentThemes = booksPreferences.customThemes.first()
            val currentFontPath = booksPreferences.settings.value.customFontPath
            booksPreferences.updateSettings { backup.toReaderSettings(currentThemes, currentFontPath) }
        }
        bookShelfBackupDataSource.importBookShelf(imported.bookShelf)
        check(
            withTimeoutOrNull(5_000) {
                preferencesRepository.applicationPreferences.first { it == imported.applicationPreferences }
                preferencesRepository.playerPreferences.first { it == imported.playerPreferences }
                imported.readerSettings?.let { backup ->
                    booksPreferences.settings.first {
                        it.lightTheme.storageKey == backup.lightThemeKey &&
                            it.darkTheme.storageKey == backup.darkThemeKey
                    }
                }
                true
            } == true,
        )
    }

    // ---------- 旧版 JSON 导出（保留向后兼容） ----------

    suspend fun exportLegacyJson(uri: Uri, includeNetworkConnections: Boolean) = withContext(Dispatchers.IO) {
        val connections = if (includeNetworkConnections) networkConnectionRepository.getConnections().first() else null
        val keys = connections.orEmpty().filter {
            it.authentication == NetworkAuthentication.SSH_KEY && it.privateKeyFileName.isNotBlank()
        }.map { it.privateKeyFileName }.distinct().associateWith { fileName ->
            val file = sshKeyStore.resolve(fileName)
            require(file.length() in 1..MAX_KEY_BYTES.toLong())
            Base64.encodeToString(file.readBytes(), Base64.NO_WRAP)
        }
        val bytes = codec.encode(
            applicationPreferences = preferencesRepository.applicationPreferences.value,
            playerPreferences = preferencesRepository.playerPreferences.value,
            networkConnections = connections,
            sshKeys = keys,
            customThemes = booksPreferences.customThemes.first(),
            readerSettings = booksPreferences.settings.first().toBackup(),
            bookShelf = bookShelfBackupDataSource.exportBookShelf(),
        ).toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_BACKUP_BYTES)
        checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
    }

    // ---------- ViewModel 用的别名 ----------

    suspend fun exportSettings(uri: Uri, includeNetworkConnections: Boolean) =
        exportZipBackup(uri, includeNetworkConnections)

    // ViewModel 传 pendingImport.rawBytes，内部直接走 ZIP 或 legacy
    suspend fun importSettings(content: ByteArray) = importZipBackup(content)

    // ---------- 连接导入 ----------

    private suspend fun importConnection(
        connection: NetworkConnection,
        keys: Map<String, String>,
        existingConnections: List<NetworkConnection>,
    ) {
        val existing = existingConnections.firstOrNull { it.id == connection.id }
        var newKey: String? = null
        var restored = connection
        if (connection.authentication == NetworkAuthentication.SSH_KEY) {
            val data = keys[connection.privateKeyFileName]?.takeIf {
                it.length <= (MAX_KEY_BYTES + 2) / 3 * 4
            }?.let { encoded ->
                try { Base64.decode(encoded, Base64.DEFAULT).takeIf { it.size in 1..MAX_KEY_BYTES } } catch (_: IllegalArgumentException) { null }
            }
            var file: File? = null
            try {
                if (data != null) {
                    file = File.createTempFile("settings-key-", ".key", context.cacheDir)
                    file.writeBytes(data)
                }
                val candidate = file
                if (candidate != null && isValidSshPrivateKey(candidate, connection.privateKeyPassphrase)) {
                    newKey = sshKeyStore.stage(android.net.Uri.fromFile(candidate)).fileName
                    restored = connection.copy(privateKeyFileName = sshKeyStore.commit(newKey))
                } else {
                    val existingKey = existing?.privateKeyFileName?.takeIf { it.isNotBlank() } ?: return
                    restored = connection.copy(privateKeyFileName = existingKey, privateKeyPassphrase = existing.privateKeyPassphrase)
                }
            } catch (exception: Exception) {
                newKey?.let { cleanupKey(it) }
                throw exception
            } finally { file?.delete() }
        } else {
            restored = connection.copy(privateKeyFileName = "", privateKeyPassphrase = "")
        }
        try { networkConnectionRepository.upsert(restored) } catch (exception: Exception) {
            newKey?.let { cleanupKey(it) }
            throw exception
        }
        existing?.privateKeyFileName?.takeIf { it.isNotBlank() && it != restored.privateKeyFileName }?.let { cleanupKey(it) }
    }

    private suspend fun cleanupKey(fileName: String) = withContext(NonCancellable + Dispatchers.IO) {
        try {
            if (networkConnectionRepository.getConnections().first().none { it.privateKeyFileName == fileName }) {
                sshKeyStore.delete(fileName)
            }
        } catch (_: Exception) { }
    }

    private companion object {
        const val MAX_BACKUP_BYTES = 64 * 1024 * 1024
        const val MAX_KEY_BYTES = 1024 * 1024
        const val MAX_ZIP_ENTRY_COUNT = 128
        const val MAX_UNCOMPRESSED_TOTAL_BYTES = 128L * 1024 * 1024
    }
}
