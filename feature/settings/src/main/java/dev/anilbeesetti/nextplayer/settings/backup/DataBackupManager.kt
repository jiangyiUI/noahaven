package dev.anilbeesetti.nextplayer.settings.backup

import android.content.Context
import android.os.Environment
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import dev.anilbeesetti.nextplayer.core.common.extensions.hasAllFilesAccess
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.media.network.NetworkClientFactory
import dev.anilbeesetti.nextplayer.core.model.DataBackupLocationType
import dev.anilbeesetti.nextplayer.core.model.WebDavBackupTarget
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.koin.core.annotation.Named
import org.koin.core.annotation.Single

const val DATA_BACKUP_FILE_NAME = "noahaven-backup.zip"
const val DEFAULT_LOCAL_BACKUP_DIR_NAME = "NoaHavenBackup"
private const val PERIODIC_BACKUP_WORK_NAME = "noahaven_data_backup_periodic"
private const val WEB_DAV_PROPFIND_BODY =
    "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
        "<D:propfind xmlns:D=\"DAV:\"><D:prop><D:resourcetype/></D:prop></D:propfind>"

/** 本地备份默认目录：内部存储根/NoaHavenBackup。 */
val defaultLocalBackupPath: String
    get() = File(Environment.getExternalStorageDirectory(), DEFAULT_LOCAL_BACKUP_DIR_NAME)
        .absolutePath

@Single
class DataBackupManager(
    private val context: Context,
    private val preferencesRepository: PreferencesRepository,
    private val settingsBackupService: SettingsBackupService,
    private val networkClientFactory: NetworkClientFactory,
    @Named(DiQualifiers.APPLICATION_SCOPE) private val applicationScope: CoroutineScope,
) {
    private val backupMutex = Mutex()
    private val httpClient = OkHttpClient()

    init {
        applicationScope.launch {
            preferencesRepository.applicationPreferences
                .distinctUntilChangedBy { prefs ->
                    listOf(
                        prefs.dataBackupEnabled,
                        prefs.dataBackupLocationType,
                        prefs.dataBackupLocalPath,
                        prefs.dataBackupWebDav,
                        prefs.dataBackupPeriodicEnabled,
                        prefs.dataBackupIntervalMinutes,
                    )
                }
                .collect { prefs -> schedulePeriodicBackup(prefs) }
        }
    }

    fun schedulePeriodicBackup(
        prefs: dev.anilbeesetti.nextplayer.core.model.ApplicationPreferences =
            preferencesRepository.applicationPreferences.value,
    ) {
        val workManager = WorkManager.getInstance(context)
        if (!prefs.dataBackupEnabled || !prefs.dataBackupPeriodicEnabled) {
            workManager.cancelUniqueWork(PERIODIC_BACKUP_WORK_NAME)
            return
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(
                if (prefs.dataBackupLocationType == DataBackupLocationType.WEBDAV) {
                    NetworkType.CONNECTED
                } else {
                    NetworkType.NOT_REQUIRED
                },
            )
            .build()

        val request = PeriodicWorkRequestBuilder<DataBackupWorker>(
            prefs.dataBackupIntervalMinutes.coerceAtLeast(MIN_PERIODIC_MINUTES),
            TimeUnit.MINUTES,
        )
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            PERIODIC_BACKUP_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    suspend fun runStartupBackupIfEnabled() {
        val prefs = preferencesRepository.getApplicationPreferences()
        if (prefs.dataBackupEnabled && prefs.dataBackupOnStartup) {
            backupNow()
        }
    }

    suspend fun runScheduledBackup() {
        val prefs = preferencesRepository.getApplicationPreferences()
        if (prefs.dataBackupEnabled && prefs.dataBackupPeriodicEnabled) {
            backupNow()
        }
    }

    suspend fun backupNow(): String = withContext(Dispatchers.IO) {
        backupMutex.withLock {
            val prefs = preferencesRepository.getApplicationPreferences()
            val bytes = settingsBackupService.createSettingsBackupBytes(
                includeNetworkConnections = true,
            )
            when (prefs.dataBackupLocationType) {
                DataBackupLocationType.LOCAL -> {
                    val saved = writeLocalBackup(prefs.dataBackupLocalPath, bytes)
                    "已备份到本地：${saved.absolutePath}"
                }

                DataBackupLocationType.WEBDAV -> {
                    val target = prefs.dataBackupWebDav
                        ?: throw IllegalStateException("请先配置 WebDAV 备份位置")
                    uploadWebDavBackup(target, bytes)
                    "已备份到 WebDAV：${target.displayName}/$DATA_BACKUP_FILE_NAME"
                }
            }
        }
    }

    suspend fun restoreNow(): String = withContext(Dispatchers.IO) {
        backupMutex.withLock {
            val prefs = preferencesRepository.getApplicationPreferences()
            val bytes = when (prefs.dataBackupLocationType) {
                DataBackupLocationType.LOCAL -> readLocalBackup(prefs.dataBackupLocalPath)
                DataBackupLocationType.WEBDAV -> readWebDavBackup(prefs.dataBackupWebDav)
            }
            settingsBackupService.importSettings(bytes)
            "已从 $DATA_BACKUP_FILE_NAME 恢复"
        }
    }

    /**
     * 保存用户输入的真实目录绝对路径，并立即尝试创建/校验。
     * 留空时使用默认目录 NoaHavenBackup；允许填写内部存储根 /storage/emulated/0。
     */
    suspend fun saveLocalBackupPath(input: String): String = withContext(Dispatchers.IO) {
        ensureLocalStorageAccess()
        val dir = resolveLocalBackupDir(input)
        if (!dir.exists() && !dir.mkdirs()) {
            throw IOException("无法创建备份目录：${dir.absolutePath}")
        }
        if (!dir.isDirectory) throw IOException("备份路径不是文件夹：${dir.absolutePath}")
        val canonicalPath = dir.absolutePath
        preferencesRepository.updateApplicationPreferences { prefs ->
            prefs.copy(dataBackupLocalPath = canonicalPath)
        }
        canonicalPath
    }

    private fun resolveLocalBackupDir(input: String): File {
        val raw = input.trim()
        if (raw.isBlank()) return File(defaultLocalBackupPath)
        val file = File(raw)
        return if (file.isAbsolute) {
            file
        } else {
            File(Environment.getExternalStorageDirectory(), raw)
        }
    }

    private fun ensureLocalStorageAccess() {
        if (!context.hasAllFilesAccess()) {
            throw IllegalStateException("请先授予“所有文件访问”权限，才能使用真实本地目录备份")
        }
    }

    suspend fun saveAndTestWebDav(target: WebDavBackupTarget) = withContext(Dispatchers.IO) {
        val normalized = target.validateAndNormalize()
        val client = networkClientFactory.create(normalized.toNetworkConnection())
        try {
            client.connect().getOrElse { throw it }
            client.listFiles("").getOrElse { throw it }
        } finally {
            runCatching { client.disconnect() }
        }
        preferencesRepository.updateApplicationPreferences { prefs ->
            prefs.copy(dataBackupWebDav = normalized)
        }
    }

    private fun writeLocalBackup(path: String, bytes: ByteArray): File {
        ensureLocalStorageAccess()
        val dir = resolveLocalBackupDir(path)
        if (!dir.exists() && !dir.mkdirs()) {
            throw IOException("无法创建备份目录：${dir.absolutePath}")
        }
        if (!dir.isDirectory) throw IOException("备份路径不是文件夹：${dir.absolutePath}")
        val target = File(dir, DATA_BACKUP_FILE_NAME)
        target.outputStream().use { output ->
            output.write(bytes)
            output.flush()
        }
        return target
    }

    private fun readLocalBackup(path: String): ByteArray {
        ensureLocalStorageAccess()
        val dir = resolveLocalBackupDir(path)
        val target = File(dir, DATA_BACKUP_FILE_NAME)
        if (!target.isFile) {
            throw IllegalStateException("目录 ${dir.absolutePath} 中没有 $DATA_BACKUP_FILE_NAME")
        }
        return target.inputStream().use { it.readBytes() }
    }

    private suspend fun uploadWebDavBackup(target: WebDavBackupTarget, bytes: ByteArray) {
        val normalized = target.validateAndNormalize()
        val folders = normalized.path.trim('/').split('/').filter { it.isNotBlank() }
        folders.forEachIndexed { index, _ ->
            ensureWebDavFolder(normalized, folders.take(index + 1))
        }

        executeWebDav(
            request = Request.Builder()
                .url(buildWebDavUrl(normalized, folders + DATA_BACKUP_FILE_NAME))
                .webDavAuth(normalized)
                .put(bytes.toRequestBody("application/zip".toMediaType()))
                .build(),
            allowedCodes = setOf(200, 201, 204),
            errorPrefix = "上传 WebDAV 备份失败",
        )
    }

    private suspend fun readWebDavBackup(target: WebDavBackupTarget?): ByteArray {
        val normalized = target?.validateAndNormalize()
            ?: throw IllegalStateException("请先配置 WebDAV 备份位置")
        val client = networkClientFactory.create(normalized.toNetworkConnection())
        try {
            client.connect().getOrElse { throw it }
            return client.openStream(DATA_BACKUP_FILE_NAME).use { it.readBytes() }
        } finally {
            runCatching { client.disconnect() }
        }
    }

    /**
     * 确保逐级目录存在。坚果云等服务的 WebDAV 入口前缀（如 /dav）本身是受保护的已存在资源，
     * 对其直接 MKCOL 会返回 403；已存在的普通目录 MKCOL 也可能返回 405。
     * 因此先用 PROPFIND(Depth: 0) 探测：存在则跳过，仅对 404 的层级发 MKCOL。
     */
    private fun ensureWebDavFolder(target: WebDavBackupTarget, segments: List<String>) {
        val url = buildWebDavUrl(target, segments)
        httpClient.newCall(
            Request.Builder()
                .url(url)
                .webDavAuth(target)
                .method(
                    "PROPFIND",
                    WEB_DAV_PROPFIND_BODY.toRequestBody("application/xml; charset=utf-8".toMediaType()),
                )
                .header("Depth", "0")
                .build(),
        ).execute().use { response ->
            if (response.code in 200..207) return
            if (response.code != 404) {
                val detail = response.body?.string()?.take(300).orEmpty()
                throw IOException("访问 WebDAV 备份目录失败：HTTP ${response.code} $detail".trim())
            }
        }

        executeWebDav(
            request = Request.Builder()
                .url(url)
                .webDavAuth(target)
                .method("MKCOL", null)
                .build(),
            allowedCodes = setOf(200, 201, 204, 405),
            errorPrefix = "创建 WebDAV 备份目录失败",
        )
    }

    private fun executeWebDav(
        request: Request,
        allowedCodes: Set<Int>,
        errorPrefix: String,
    ) {
        httpClient.newCall(request).execute().use { response ->
            if (response.code !in allowedCodes) {
                val detail = response.body?.string()?.take(300).orEmpty()
                throw IOException("$errorPrefix：HTTP ${response.code} $detail".trim())
            }
        }
    }

    private fun Request.Builder.webDavAuth(target: WebDavBackupTarget): Request.Builder {
        if (target.username.isNotBlank()) {
            header(
                "Authorization",
                Credentials.basic(target.username.trim(), target.password),
            )
        }
        return this
    }

    private fun buildWebDavUrl(target: WebDavBackupTarget, segments: List<String>): HttpUrl {
        val scheme = if (target.useHttps) "https" else "http"
        val rawHost = target.host.trim().removePrefix("http://").removePrefix("https://")
        require(rawHost.isNotBlank()) { "请填写 WebDAV 主机或 IP" }
        val base = requireNotNull(
            if ("://" in target.host.trim()) {
                target.host.trim().toHttpUrlOrNull()
            } else {
                "$scheme://$rawHost".toHttpUrlOrNull()
            },
        ) { "WebDAV 主机地址无效" }

        val builder = HttpUrl.Builder()
            .scheme(base.scheme)
            .host(base.host)
            .port(target.port ?: base.port)
        base.pathSegments.filter { it.isNotBlank() }.forEach(builder::addPathSegment)
        segments.filter { it.isNotBlank() }.forEach(builder::addPathSegment)
        return builder.build()
    }

    private fun WebDavBackupTarget.validateAndNormalize(): WebDavBackupTarget {
        val host = host.trim()
        require(host.isNotBlank()) { "请填写 WebDAV 主机或 IP" }
        val parsedPort = port ?: if (useHttps) 443 else 80
        require(parsedPort in 1..65535) { "端口范围应为 1-65535" }
        return copy(
            name = name.trim(),
            host = host,
            port = parsedPort,
            path = path.trim().trim('/'),
            username = username.trim(),
        )
    }

    companion object {
        const val MIN_PERIODIC_MINUTES = 15L
    }
}

class DataBackupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        return try {
            org.koin.core.context.GlobalContext.get()
                .get<DataBackupManager>()
                .runScheduledBackup()
            Result.success()
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
