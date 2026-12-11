package dev.anilbeesetti.nextplayer.settings.backup

import android.content.Context
import android.net.Uri
import android.util.Base64
import dev.anilbeesetti.nextplayer.core.database.dao.BookDao
import dev.anilbeesetti.nextplayer.core.database.dao.BookPasswordDao
import dev.anilbeesetti.nextplayer.core.database.dao.ComicProgressDao
import dev.anilbeesetti.nextplayer.core.database.dao.MediumStateDao
import dev.anilbeesetti.nextplayer.core.data.repository.NetworkConnectionRepository
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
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
    // 进度表 DAO（ZIP 格式才会写入，JSON 格式不碰）：
    private val mediumStateDao: MediumStateDao,
    private val comicProgressDao: ComicProgressDao,
    private val bookDao: BookDao,
    private val bookPasswordDao: BookPasswordDao,
) {
    private val codec = SettingsBackupCodec(
        subtitleEncodings = context.resources.getStringArray(R.array.charsets_list).map {
            it.substringAfterLast(
                delimiter = "(",
                missingDelimiterValue = "",
            )
                .substringBeforeLast(delimiter = ")")
        }.toSet(),
    )

    private val rowJson = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    // ---------- 新版 ZIP 导出/导入 ----------

    suspend fun exportZipBackup(uri: Uri, includeNetworkConnections: Boolean): Unit =
        withContext(Dispatchers.IO) {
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
                Base64.encodeToString(
                    file.readBytes(),
                    Base64.NO_WRAP,
                )
            }

            // 1. settings.json：沿用旧 JSON 格式（Codec.encode 的产物直接塞进 ZIP）
            val settingsJson = codec.encode(
                applicationPreferences = prefs,
                playerPreferences = playerPrefs,
                networkConnections = connections,
                sshKeys = keys,
                customThemes = booksPreferences.customThemes.first(),
                readerSettings = booksPreferences.settings.first().toBackup(),
                bookShelf = bookShelfBackupDataSource.exportBookShelf(),
            )

            // 2. metadata.zip：把 settings.json + 各进度表 json 打包
            val metaBytes = ByteArrayOutputStream().use { metaOut ->
                ZipOutputStream(metaOut).use { metaZip ->
                    writeEntry(metaZip, "settings.json", settingsJson)

                    // Room 进度表（空的也写 []，导入时按 upsert 合并）
                    val mediaRows = mediumStateDao.getAllSync().map { it.toBackupRow() }
                    writeEntry(metaZip, "media_state.json", rowJson.encodeToString(mediaRows))

                    val comicRows = comicProgressDao.getAll().map { it.toBackupRow() }
                    writeEntry(metaZip, "comic_progress.json", rowJson.encodeToString(comicRows))

                    // BookEntity 只拷进度字段 + path（重扫会重建 title/author/size）
                    val bookRows = bookDao.getAll().map { it.toBackupRow() }
                    writeEntry(metaZip, "book_progress.json", rowJson.encodeToString(bookRows))

                    val pwdRows = bookPasswordDao.getAll().map { it.toBackupRow() }
                    writeEntry(metaZip, "book_password.json", rowJson.encodeToString(pwdRows))
                }
                metaOut.toByteArray()
            }

            // 3. 外层 ZIP：manifest.json + metadata.zip
            val createdAt = java.time.Instant.now().toString()
            val manifest = BackupManifest(
                format = "nextplayer_full_backup",
                version = 1,
                createdAt = createdAt,
                dataTypes = listOf("metadata"),
                fileCounts = mapOf("metadata" to 1),
            )
            val manifestJson = rowJson.encodeToString(manifest)

            val outerBytes = ByteArrayOutputStream().use { outerOut ->
                ZipOutputStream(outerOut).use { outerZip ->
                    writeEntry(outerZip, BackupFilenames.MANIFEST, manifestJson)
                    writeEntry(outerZip, BackupFilenames.METADATA, metaBytes)
                }
                outerOut.toByteArray()
            }

            require(outerBytes.size <= MAX_BACKUP_BYTES) {
                "备份大小 ${outerBytes.size} 超过上限 ${MAX_BACKUP_BYTES}"
            }
            checkNotNull(
                context.contentResolver.openOutputStream(uri, "wt"),
            ).use { it.write(outerBytes) }
        }

    private fun ZipOutputStream.writeEntry(name: String, content: String) {
        writeEntry(name, content.toByteArray(Charsets.UTF_8))
    }

    private fun ZipOutputStream.writeEntry(name: String, content: ByteArray) {
        putNextEntry(ZipEntry(name))
        write(content)
        closeEntry()
    }

    suspend fun importZipBackup(content: ByteArray): Unit = withContext(Dispatchers.IO) {
        // 外层 ZIP：先判断是不是 ZIP（0x50 0x4B magic）
        val outerEntries = tryCollectZipEntries(content)
        if (outerEntries == null) {
            // 不是 ZIP：回退成旧版 JSON 导入（用户选了 legacy .json）
            importLegacyJson(content.decodeToString())
            return@withContext
        }

        val manifestText = outerEntries[BackupFilenames.MANIFEST]
        if (manifestText == null) {
            throw IllegalArgumentException("备份缺少 manifest.json，不是有效的 NextPlayer ZIP 备份")
        }
        val manifest = runCatching { rowJson.decodeFromString<BackupManifest>(manifestText) }
            .getOrElse { throw IllegalArgumentException("manifest.json 解析失败: ${it.message}") }

        val metaBytes = outerEntries[BackupFilenames.METADATA]
            ?: throw IllegalArgumentException("备份缺少 metadata.zip")
        val metaEntries = tryCollectZipEntries(metaBytes)
            ?: throw IllegalArgumentException("metadata.zip 解析失败")

        // 旧版 settings.json（存在则走完整设置导入）
        val settingsJson = metaEntries["settings.json"]
        if (settingsJson != null) {
            importLegacyJson(settingsJson.decodeToString())
        }

        // 新版进度表：逐个 upsert 到 Room
        importTableIfPresent(metaEntries, "media_state.json") { rows: List<MediumStateRow> ->
            mediumStateDao.upsertAll(rows.map { it.toEntity() })
        }
        importTableIfPresent(metaEntries, "comic_progress.json") { rows: List<ComicProgressRow> ->
            rows.forEach { comicProgressDao.upsert(it.toEntity()) }
        }
        importTableIfPresent(metaEntries, "book_progress.json") { rows: List<BookProgressRow> ->
            bookDao.upsertAll(rows.map { it.toEntity() })
        }
        importTableIfPresent(metaEntries, "book_password.json") { rows: List<BookPasswordRow> ->
            bookPasswordDao.upsertAll(rows.map { it.toEntity() })
        }
    }

    private suspend inline fun <reified T> importTableIfPresent(
        entries: Map<String, ByteArray>,
        filename: String,
        noinline block: suspend (List<T>) -> Unit,
    ) {
        val bytes = entries[filename] ?: return
        val rows = runCatching { rowJson.decodeFromString<List<T>>(bytes.decodeToString()) }.getOrNull()
        if (!rows.isNullOrEmpty()) {
            runCatching { block(rows) }
        }
    }

    private fun tryCollectZipEntries(content: ByteArray): Map<String, ByteArray>? = runCatching {
        val result = mutableMapOf<String, ByteArray>()
        ZipInputStream(content.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val buffer = ByteArrayOutputStream()
                val tmp = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val n = zip.read(tmp)
                    if (n <= 0) break
                    buffer.write(tmp, 0, n)
                }
                result[entry.name] = buffer.toByteArray()
                zip.closeEntry()
            }
        }
        result
    }.getOrNull()

    suspend fun readSettings(uri: Uri): String = withContext(Dispatchers.IO) {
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
        // 这里按用户选择的 .json / .zip 后缀 + magic number 判断：
        // 让调用方（UI）决定展示"ZIP 备份"还是"旧版 JSON"的预览。
        // 旧版 SettingsBackupCodec.parse 走 JSON 文本；ZIP 这里只返回 "ZIP_BACKUP" 标记。
        val magic = if (content.size >= 4) content[0].toInt() or (content[1].toInt() shl 8) else 0
        if (magic == 0x4b50 /* "PK" ZIP magic */) {
            zipPreview(content)
        } else {
            content.decodeToString().removePrefix("\uFEFF").also {
                codec.parse(it) // 会先 validate JSON 结构
            }
        }
    }

    private fun zipPreview(content: ByteArray): String {
        val entries = tryCollectZipEntries(content) ?: return "无效的备份文件"
        val manifest = entries[BackupFilenames.MANIFEST]?.let {
            runCatching { rowJson.decodeFromString<BackupManifest>(it.decodeToString()) }.getOrNull()
        }
        val version = manifest?.version ?: "?"
        val createdAt = manifest?.createdAt ?: "unknown"
        val metaEntries = entries[BackupFilenames.METADATA]?.let { tryCollectZipEntries(it) }
        val parts = mutableListOf<String>()
        metaEntries?.forEach { (name, bytes) ->
            parts += "• $name (${bytes.size} bytes)"
        }
        return buildString {
            append("NextPlayer ZIP 备份 v$version\n")
            append("创建时间: $createdAt\n")
            append("包含数据:\n")
            parts.forEach { appendLine(it) }
        }
    }

    /**
     * 旧版 JSON 导入（向后兼容）：
     * 只导入 settings.json 里的设置 + 书架 + 网络连接，不碰 Room 进度表。
     */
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
            val customThemes = booksPreferences.customThemes.first()
            val currentFontPath = booksPreferences.settings.value.customFontPath
            booksPreferences.updateSettings { _ ->
                backup.toReaderSettings(customThemes, currentFontPath)
            }
        }
        bookShelfBackupDataSource.importBookShelf(imported.bookShelf)
        check(
            withTimeoutOrNull(5_000) {
                preferencesRepository.applicationPreferences.first {
                    it == imported.applicationPreferences
                }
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

    // ---------- 旧版导出（保留用于向后兼容，新包一律导 ZIP） ----------

    suspend fun exportLegacyJson(uri: Uri, includeNetworkConnections: Boolean): Unit =
        withContext(Dispatchers.IO) {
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

    // ---------- 给 ViewModel 用的别名（内部统一走 ZIP） ----------

    suspend fun exportSettings(uri: Uri, includeNetworkConnections: Boolean) =
        exportZipBackup(uri, includeNetworkConnections)

    suspend fun importSettings(content: ByteArray) = importZipBackup(content)

    // ---------- 连接导入（完全照搬旧实现） ----------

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
                try {
                    Base64.decode(encoded, Base64.DEFAULT).takeIf { it.size in 1..MAX_KEY_BYTES }
                } catch (_: IllegalArgumentException) { null }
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
        } catch (_: Exception) { /* startup reconciliation handles cleanup */ }
    }

    private companion object {
        const val MAX_BACKUP_BYTES = 64 * 1024 * 1024   // ZIP 稍大，提到 64MB
        const val MAX_KEY_BYTES = 1024 * 1024
    }
}
