package dev.anilbeesetti.nextplayer.feature.player.ai

import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.koin.core.annotation.Named
import org.koin.core.annotation.Single

data class AiTranslationModelState(
    val loaded: Boolean = false,
    val downloaded: Set<String> = emptySet(),
    val busy: Set<String> = emptySet(),
    val progress: Map<String, Float?> = emptyMap(),
    val errors: Map<String, String> = emptyMap(),
    val errorDetails: Map<String, String> = emptyMap(),
)

@Single
class AiTranslationModelManager(
    private val engine: AiTranslationEngine,
    @Named(DiQualifiers.IO_DISPATCHER) private val ioDispatcher: CoroutineDispatcher,
    @Named(DiQualifiers.APPLICATION_SCOPE) private val applicationScope: CoroutineScope,
) {
    private val _state = MutableStateFlow(AiTranslationModelState())
    val state: StateFlow<AiTranslationModelState> = _state.asStateFlow()

    fun refresh() {
        applicationScope.launch(ioDispatcher) {
            runCatching { engine.downloadedLanguages() }
                .onSuccess { languages ->
                    _state.value = _state.value.copy(
                        loaded = true,
                        downloaded = languages + "en",
                        errors = _state.value.errors - "",
                        errorDetails = _state.value.errorDetails - "",
                    )
                }
                .onFailure { error ->
                    android.util.Log.w("NoaAiTranslation", "downloaded language query failed", error)
                    _state.value = _state.value.copy(
                        loaded = true,
                        downloaded = _state.value.downloaded + "en",
                    )
                }
        }
    }

    fun download(language: String) {
        if (language == "en") {
            _state.value = _state.value.copy(downloaded = _state.value.downloaded + "en")
            return
        }
        if (language in _state.value.busy) return
        applicationScope.launch(ioDispatcher) {
            _state.value = _state.value.copy(
                busy = _state.value.busy + language,
                progress = _state.value.progress + (language to 0f),
                errors = _state.value.errors - language,
                errorDetails = _state.value.errorDetails - language,
            )
            runCatching {
                engine.downloadLanguage(language) { value ->
                    _state.value = _state.value.copy(
                        progress = _state.value.progress + (language to value),
                    )
                }
            }
                .onSuccess {
                    _state.value = _state.value.copy(
                        busy = _state.value.busy - language,
                        progress = _state.value.progress - language,
                        downloaded = _state.value.downloaded + language,
                        errors = _state.value.errors - language,
                        errorDetails = _state.value.errorDetails - language,
                    )
                    refresh()
                }
                .onFailure { error ->
                    if (error is kotlinx.coroutines.CancellationException) throw error
                    _state.value = _state.value.copy(
                        busy = _state.value.busy - language,
                        progress = _state.value.progress - language,
                    )
                    reportError(language, error)
                }
        }
    }

    fun delete(language: String) {
        if (language == "en") return
        if (language in _state.value.busy) return
        applicationScope.launch(ioDispatcher) {
            _state.value = _state.value.copy(
                busy = _state.value.busy + language,
                progress = _state.value.progress - language,
            )
            runCatching { engine.deleteLanguage(language) }
                .onSuccess {
                    _state.value = _state.value.copy(
                        busy = _state.value.busy - language,
                        downloaded = _state.value.downloaded - language,
                    )
                    refresh()
                }
                .onFailure { error ->
                    _state.value = _state.value.copy(busy = _state.value.busy - language)
                    reportError(language, error)
                }
        }
    }

    fun errorFor(language: String): String? = _state.value.errors[language]

    private fun reportError(language: String, error: Throwable) {
        val details = error.stackTraceToString()
        android.util.Log.e("NoaAiTranslation", "language model operation failed: $language", error)
        _state.value = _state.value.copy(
            errors = _state.value.errors + (language to errorReadable(error)),
            errorDetails = _state.value.errorDetails + (language to details),
        )
    }

    private fun errorReadable(error: Throwable): String =
        error.message?.takeIf { it.isNotBlank() }
            ?: error.javaClass.name + "：翻译语言包操作失败，请稍后重试"
}
