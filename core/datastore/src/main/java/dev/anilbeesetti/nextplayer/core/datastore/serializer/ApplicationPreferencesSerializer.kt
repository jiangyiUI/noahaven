package dev.anilbeesetti.nextplayer.core.datastore.serializer

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import dev.anilbeesetti.nextplayer.core.model.AppTheme
import dev.anilbeesetti.nextplayer.core.model.ApplicationPreferences
import java.io.InputStream
import java.io.OutputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.decodeFromString

object ApplicationPreferencesSerializer : Serializer<ApplicationPreferences> {

    private val jsonFormat = Json { ignoreUnknownKeys = true }
    override val defaultValue: ApplicationPreferences
        get() = ApplicationPreferences()

    override suspend fun readFrom(input: InputStream): ApplicationPreferences {
        try {
            val content = input.readBytes().decodeToString()
            val json = jsonFormat.parseToJsonElement(content).jsonObject
            val preferences = jsonFormat.decodeFromString<ApplicationPreferences>(content)
            // 旧版本没有 appTheme：保留用户原来的动态开关选择。
            return if ("appTheme" !in json) {
                preferences.copy(
                    appTheme = if (json["useDynamicColors"]?.jsonPrimitive?.booleanOrNull != false) {
                        AppTheme.DYNAMIC
                    } else {
                        AppTheme.LAVENDER
                    },
                )
            } else {
                preferences
            }
        } catch (exception: Exception) {
            throw CorruptionException(
                message = "Cannot read datastore",
                cause = exception,
            )
        }
    }

    @Suppress("BlockingMethodInNonBlockingContext")
    override suspend fun writeTo(t: ApplicationPreferences, output: OutputStream) {
        output.write(
            jsonFormat.encodeToString(
                serializer = ApplicationPreferences.serializer(),
                value = t,
            ).encodeToByteArray(),
        )
    }
}
