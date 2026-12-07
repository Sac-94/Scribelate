package com.sac.scribelate.data

import android.content.Context
import android.net.Uri
import com.sac.scribelate.R
import com.sac.scribelate.api.ElevenLabsApi
import com.sac.scribelate.api.GeminiTranslateApi
import com.sac.scribelate.util.AudioCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException

/** A failure the UI can explain to the person. */
class TranscribeException(
    val kind: Kind,
    message: String? = null,
    cause: Throwable? = null,
    /** True when updating/checking the API key in Settings can resolve the error. */
    val actionableSettings: Boolean = (kind == Kind.MISSING_KEY) || (kind == Kind.BAD_KEY),
    val engine: Engine = Engine.ELEVENLABS,
) : Exception(message, cause) {

    enum class Kind {
        MISSING_KEY,
        BAD_KEY,
        QUOTA_EXCEEDED,
        NO_AUDIO,
        NO_SPEECH,
        NETWORK,
        UNREADABLE,
        API,
        UNKNOWN,
    }

    enum class Engine {
        ELEVENLABS,
        GEMINI,
    }

    /** True when the fix is to enter or check the active engine's API key in Settings. */
    val needsKey: Boolean
        get() = actionableSettings
}

/**
 * Transcribes one shared audio file using either:
 * - **ElevenLabs** (with Google Translate app handoff), or
 * - **Gemini** all-in-one (transcribing + translating in a single multimodal call).
 */
class Transcriber(context: Context, private val settings: Settings) {
    internal val appContext: Context = context.applicationContext

    class Outcome(
        val fileName: String,
        val transcript: String,
        /** Set when Gemini mode produced a translation into a different language. */
        val translation: String?,
        /** Retained for compatibility when translation fails separately. */
        val translationError: String?,
    )

    suspend fun transcribe(uri: Uri): Outcome {
        val useGemini = !settings.useTranslateApp
        val engine = if (useGemini) TranscribeException.Engine.GEMINI else TranscribeException.Engine.ELEVENLABS
        val key = (if (useGemini) settings.geminiApiKey else settings.elevenLabsKey).trim()
        if (key.isEmpty()) {
            throw TranscribeException(TranscribeException.Kind.MISSING_KEY, engine = engine)
        }

        val audio = try {
            AudioCache.copy(appContext, uri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw TranscribeException(TranscribeException.Kind.UNREADABLE, e.message, e, engine = engine)
        }

        try {
            val transcript: String
            var translation: String? = null

            if (useGemini) {
                val sourceLangName = settings.sourceLanguage.trim()
                    .takeIf { it.isNotEmpty() }
                    ?.let { Languages.nameForCode(it) }
                val targetCode = settings.targetLanguage
                val (rawTranscript, rawTranslation) = try {
                    GeminiTranslateApi.transcribeAndTranslate(
                        audio = audio.file,
                        fileName = audio.uploadName,
                        mimeType = audio.mimeType,
                        apiKey = key,
                        modelId = settings.geminiModel,
                        sourceLanguageName = sourceLangName,
                        targetLanguageName = Languages.nameForCode(targetCode),
                        targetLanguageCode = targetCode,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: GeminiTranslateApi.ApiException) {
                    throw classifyGeminiException(e)
                } catch (e: IOException) {
                    throw TranscribeException(
                        kind = TranscribeException.Kind.NETWORK,
                        message = e.message,
                        cause = e,
                        engine = TranscribeException.Engine.GEMINI,
                    )
                } catch (e: JSONException) {
                    throw TranscribeException(
                        kind = TranscribeException.Kind.API,
                        message = "Unexpected answer from Gemini",
                        cause = e,
                        engine = TranscribeException.Engine.GEMINI,
                    )
                } catch (e: Exception) {
                    throw TranscribeException(
                        kind = TranscribeException.Kind.API,
                        message = e.message,
                        cause = e,
                        engine = TranscribeException.Engine.GEMINI,
                    )
                }
                transcript = rawTranscript.trim()
                translation = rawTranslation.trim()
                    .takeIf { it.isNotEmpty() && !it.equals(transcript, ignoreCase = true) }
            } else {
                val sourceLang = settings.sourceLanguage.trim().ifBlank { null }
                transcript = try {
                    ElevenLabsApi.transcribe(
                        audio = audio.file,
                        fileName = audio.uploadName,
                        mimeType = audio.mimeType,
                        apiKey = key,
                        languageCode = sourceLang,
                    ).trim()
                } catch (e: ElevenLabsApi.ApiException) {
                    throw classifyApiException(e)
                } catch (e: IOException) {
                    throw TranscribeException(
                        kind = TranscribeException.Kind.NETWORK,
                        message = e.message,
                        cause = e,
                        engine = TranscribeException.Engine.ELEVENLABS,
                    )
                } catch (e: JSONException) {
                    throw TranscribeException(
                        kind = TranscribeException.Kind.API,
                        message = "Unexpected answer from ElevenLabs",
                        cause = e,
                        engine = TranscribeException.Engine.ELEVENLABS,
                    )
                }
            }

            if (transcript.isEmpty()) {
                throw TranscribeException(TranscribeException.Kind.NO_SPEECH, engine = engine)
            }

            withContext(Dispatchers.IO) {
                settings.addHistory(
                    Settings.HistoryEntry(
                        file = audio.displayName,
                        transcription = transcript,
                        translation = translation.orEmpty(),
                        timestamp = System.currentTimeMillis(),
                    ),
                )
            }
            return Outcome(audio.displayName, transcript, translation, null)
        } finally {
            audio.file.delete()
        }
    }

    internal companion object {
        fun classifyApiException(e: ElevenLabsApi.ApiException): TranscribeException {
            if (e.statusCode != 401) {
                return TranscribeException(TranscribeException.Kind.API, e.message, e)
            }
            return when (val status = e.errorStatus?.lowercase()) {
                "quota_exceeded" -> TranscribeException(
                    kind = TranscribeException.Kind.QUOTA_EXCEEDED,
                    message = e.message,
                    cause = e,
                )

                null,
                "invalid_api_key",
                "invalid_token",
                "authentication_error" ->
                    TranscribeException(
                        kind = TranscribeException.Kind.BAD_KEY,
                        message = e.message,
                        cause = e,
                    )

                else -> TranscribeException(
                    kind = TranscribeException.Kind.API,
                    message = e.message,
                    cause = e,
                    actionableSettings = (status == "missing_permissions"),
                )
            }
        }

        fun classifyGeminiException(e: GeminiTranslateApi.ApiException): TranscribeException {
            val status = e.errorStatus
            val msg = e.message.orEmpty()
            val isBadKey = (e.statusCode == 401) ||
                (e.statusCode == 403) ||
                (status == "API_KEY_INVALID") ||
                ((status == "INVALID_ARGUMENT") && msg.contains("API key", ignoreCase = true))
            return when {
                isBadKey ->
                    TranscribeException(
                        kind = TranscribeException.Kind.BAD_KEY,
                        message = msg,
                        cause = e,
                        engine = TranscribeException.Engine.GEMINI,
                    )

                e.statusCode == 429 -> TranscribeException(
                    kind = TranscribeException.Kind.QUOTA_EXCEEDED,
                    message = msg,
                    cause = e,
                    engine = TranscribeException.Engine.GEMINI,
                )

                else -> TranscribeException(
                    kind = TranscribeException.Kind.API,
                    message = msg,
                    cause = e,
                    engine = TranscribeException.Engine.GEMINI,
                )
            }
        }
    }
}

/** The combined result of one or more shared files. */
class Batch(
    val transcript: String,
    val translation: String?,
    val translationError: String?,
)

/**
 * Transcribes every file in order, reporting progress as it goes.
 * With several files, the ones that worked are kept when another fails; a wrong or missing key
 * or exhausted quota fails them all, so that error is thrown straight away.
 */
suspend fun Transcriber.transcribeAll(
    uris: List<Uri>,
    onProgress: (current: Int, total: Int) -> Unit,
): Batch {
    val total = uris.size
    val transcripts = ArrayList<String>()
    val translations = ArrayList<String>()
    var translationError: String? = null

    for ((index, uri) in uris.withIndex()) {
        onProgress(index + 1, total)
        try {
            val outcome = transcribe(uri)
            transcripts += labelledResult(outcome.fileName, outcome.transcript, total)
            outcome.translation?.let { translations += labelledResult(outcome.fileName, it, total) }
            outcome.translationError?.let { translationError = it }
        } catch (e: TranscribeException) {
            if ((total == 1) || e.needsKey || (e.kind == TranscribeException.Kind.QUOTA_EXCEEDED)) {
                throw e
            }
            val name = withContext(Dispatchers.IO) { AudioCache.displayName(appContext, uri) }
            transcripts += appContext.getString(R.string.file_failed, name)
        }
    }
    return Batch(
        transcript = transcripts.joinToString("\n\n"),
        translation = translations.takeIf { it.isNotEmpty() }?.joinToString("\n\n"),
        translationError = translationError,
    )
}

/** With several files at once each result gets its file name above it; a single one stays bare. */
fun labelledResult(fileName: String, text: String, totalFiles: Int): String =
    if (totalFiles > 1) "[$fileName]\n$text" else text
