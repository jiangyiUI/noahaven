package dev.anilbeesetti.nextplayer.settings.backup

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import dev.anilbeesetti.nextplayer.core.data.repository.NetworkConnectionRepository
import dev.anilbeesetti.nextplayer.core.data.repository.fake.FakePreferencesRepository
import dev.anilbeesetti.nextplayer.core.database.dao.BookDao
import dev.anilbeesetti.nextplayer.core.database.dao.BookPasswordDao
import dev.anilbeesetti.nextplayer.core.database.dao.ComicPasswordDao
import dev.anilbeesetti.nextplayer.core.database.dao.ComicProgressDao
import dev.anilbeesetti.nextplayer.core.database.dao.MediumStateDao
import dev.anilbeesetti.nextplayer.core.media.index.BookFileIndex
import dev.anilbeesetti.nextplayer.core.media.network.keys.SshKeyStore
import dev.anilbeesetti.nextplayer.core.media.network.keys.StagedSshKey
import dev.anilbeesetti.nextplayer.core.model.NetworkConnection
import dev.anilbeesetti.nextplayer.feature.books.data.BookShelfBackupData
import dev.anilbeesetti.nextplayer.feature.books.data.BookShelfBackupDataSource
import dev.anilbeesetti.nextplayer.feature.books.data.BooksPreferences
import java.io.File
import java.io.FileNotFoundException
import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class SettingsBackupServiceTest {
    private val preferences = FakePreferencesRepository()
    private val booksPreferences = BooksPreferences(RuntimeEnvironment.getApplication())
    private val importedBookShelf = mutableListOf<BookShelfBackupData>()
    private val bookShelfDataSource = object : BookShelfBackupDataSource {
        override suspend fun exportBookShelf(): BookShelfBackupData = BookShelfBackupData()
        override suspend fun importBookShelf(data: BookShelfBackupData) {
            importedBookShelf.add(data)
        }
    }
    private val service = SettingsBackupService(
        context = RuntimeEnvironment.getApplication(),
        preferencesRepository = preferences,
        networkConnectionRepository = object : NetworkConnectionRepository {
            override fun getConnections(): Flow<List<NetworkConnection>> = flowOf(emptyList())
            override suspend fun getConnection(id: Long): NetworkConnection? = null
            override suspend fun upsert(connection: NetworkConnection): Long = error("Not used")
            override suspend fun delete(id: Long) = Unit
        },
        sshKeyStore = object : SshKeyStore {
            override suspend fun stage(uri: Uri): StagedSshKey = error("Not used")
            override fun resolve(fileName: String): File = error("Not used")
            override suspend fun commit(fileName: String): String = error("Not used")
            override suspend fun delete(fileName: String) = Unit
        },
        booksPreferences = booksPreferences,
        bookShelfBackupDataSource = bookShelfDataSource,
        mediumStateDao = noOpProxy(),
        comicProgressDao = noOpProxy(),
        bookDao = noOpProxy(),
        bookFileIndex = noOpProxy(),
        bookPasswordDao = noOpProxy(),
        comicPasswordDao = noOpProxy(),
    )

    /** 这些测试只验证设置 JSON/ZIP，不操作进度表；getAll 返回空表，其余写操作静默。 */
    private inline fun <reified T : Any> noOpProxy(): T {
        val type = T::class.java
        return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, args ->
            when (method.name) {
                "getAll", "getAllSync" -> emptyList<Any>()
                "toString" -> "NoOp(${type.simpleName})"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    java.lang.Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    java.lang.Float.TYPE -> 0f
                    java.lang.Double.TYPE -> 0.0
                    java.lang.Void.TYPE -> null
                    else -> if (
                        method.name.startsWith("get") ||
                        method.name.startsWith("observe") ||
                        method.name.startsWith("find") ||
                        method.name.startsWith("resolve")
                    ) {
                        null
                    } else {
                        Unit
                    }
                }
            }
        } as T
    }

    @Test
    fun exportsReadableJsonToSelectedDocumentAndTruncatesOldContents() = runBlocking {
        val file = File.createTempFile(
            "settings-backup",
            ".json",
        )
        val uri = Uri.fromFile(file)
        file.writeText("x".repeat(100_000))
        try {
            preferences.updatePlayerPreferences { it.copy(autoplay = false) }
            service.exportSettings(
                uri,
                includeNetworkConnections = false,
            )
            val content = service.readSettings(uri)
            preferences.updatePlayerPreferences { it.copy(autoplay = true) }
            service.importSettings(content)
            assertFalse(preferences.playerPreferences.value.autoplay)
        } finally {
            file.delete()
        }
    }

    @Test
    fun exportsAndImportsReaderSettingsAndBookShelf() = runBlocking {
        val file = File.createTempFile("settings-backup", ".json")
        val uri = Uri.fromFile(file)
        try {
            booksPreferences.updateSettings { it.copy(oneHandMode = true, fontSizeSp = 24f) }
            service.exportSettings(uri, includeNetworkConnections = false)
            booksPreferences.updateSettings { it.copy(oneHandMode = false, fontSizeSp = 19f) }
            importedBookShelf.clear()
            service.importSettings(service.readSettings(uri))
            assertTrue(booksPreferences.settings.value.oneHandMode)
            assertEquals(24f, booksPreferences.settings.value.fontSizeSp, 0.001f)
            assertEquals(1, importedBookShelf.size)
        } finally {
            file.delete()
        }
    }

    @Test
    fun malformedDocumentDoesNotChangeAnyPreferences() = runBlocking {
        val application = preferences.applicationPreferences.value
        val player = preferences.playerPreferences.value
        try {
            service.importSettings("{broken")
            error("Malformed settings were accepted")
        } catch (_: IllegalArgumentException) {
            assertEquals(
                application,
                preferences.applicationPreferences.value,
            )
            assertEquals(
                player,
                preferences.playerPreferences.value,
            )
        }
    }

    @Test
    @Config(sdk = [35])
    fun failedDocumentWriteIsReportedWithoutDeletingSelectedDocument() = runBlocking {
        val provider = FailedWriteProvider()
        provider.attachInfo(
            RuntimeEnvironment.getApplication(),
            ProviderInfo().apply { authority = "media" },
        )
        ShadowContentResolver.registerProviderInternal(
            "media",
            provider,
        )
        try {
            service.exportSettings(
                provider.document,
                includeNetworkConnections = false,
            )
            error("A failed write was reported as an export")
        } catch (_: FileNotFoundException) {
            assertEquals(
                emptyList<Uri>(),
                provider.deleted,
            )
        }
    }

    private class FailedWriteProvider : ContentProvider() {
        val document: Uri = Uri.parse("content://media/external/downloads/42")
        val deleted = mutableListOf<Uri>()

        override fun onCreate(): Boolean = true
        override fun getType(uri: Uri): String = "application/json"
        override fun insert(uri: Uri, values: ContentValues?): Uri = error("Not used")

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
            throw FileNotFoundException("Cannot write document")

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            deleted.add(uri)
            return 1
        }

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int = 1

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor? = null
    }
}
