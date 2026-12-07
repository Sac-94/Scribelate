package com.sac.scribelate.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

object ElevenLabsApi {
    private const val ENDPOINT = "https://api.elevenlabs.io/v1/speech-to-text"
    internal const val MODEL_ID = "scribe_v3"

    /**
     * An error answer from ElevenLabs; [statusCode] and [errorStatus] (from `detail.status`)
     * let callers distinguish a bad key from quota, permission, or network issues.
     */
    class ApiException(
        val statusCode: Int,
        val errorStatus: String?,
        message: String,
    ) : IOException(message)

    internal data class ErrorDetail(
        val status: String?,
        val message: String,
    )

    /**
     * Streams [audio] to ElevenLabs and returns the transcript.
     * [languageCode] null means auto-detect, which is what most voice notes want.
     */
    suspend fun transcribe(
        audio: File,
        fileName: String,
        mimeType: String?,
        apiKey: String,
        languageCode: String? = null,
    ): String = withContext(Dispatchers.IO) {
        val mediaType = audioMediaType(fileName, mimeType).toMediaType()
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", fileName, audio.asRequestBody(mediaType))
            .addFormDataPart("model_id", MODEL_ID)
            // Voice notes read better without "(laughter)"-style tags mixed into the text.
            .addFormDataPart("tag_audio_events", "false")
        if (!languageCode.isNullOrBlank()) {
            body.addFormDataPart("language_code", languageCode)
        }

        val request = Request.Builder()
            .url(ENDPOINT)
            .header("xi-api-key", apiKey)
            .post(body.build())
            .build()

        HttpClient.shared.newCall(request).await().use { response ->
            val raw = response.body.string()
            if (!response.isSuccessful) {
                val parsed = parseErrorDetail(response.code, raw)
                throw ApiException(response.code, parsed.status, parsed.message)
            }
            parseText(raw)
        }
    }

    internal fun audioMediaType(fileName: String, mimeType: String?): String {
        val byExtension = when (fileName.substringAfterLast('.', "").lowercase()) {
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "ogg", "opus", "oga" -> "audio/ogg"
            "m4a", "mp4" -> "audio/mp4"
            "aac" -> "audio/aac"
            "flac" -> "audio/flac"
            "webm" -> "audio/webm"
            "3gp", "3gpp" -> "audio/3gpp"
            "amr" -> "audio/amr"
            else -> null
        }
        if (byExtension != null) return byExtension

        // WhatsApp reports "audio/ogg; codecs=opus"; keep only the type itself.
        val declared = mimeType?.substringBefore(';')?.trim()?.lowercase()
        return if ((declared != null) && declared.startsWith("audio/")) declared else "audio/mpeg"
    }

    internal fun parseErrorDetail(code: Int, raw: String): ErrorDetail {
        val detail: Any? = try {
            JSONObject(raw).opt("detail")
        } catch (_: Exception) {
            null
        }
        val status = (detail as? JSONObject)
            ?.let { it.optString("status").ifBlank { it.optString("code") } }
            ?.takeIf { it.isNotBlank() }
        val rawMessage = when (detail) {
            is JSONObject -> detail.optString("message").ifBlank { detail.optString("status") }
            is JSONArray -> detail.optJSONObject(0)?.optString("msg").orEmpty()
            is String -> detail
            else -> ""
        }
        val message = when {
            rawMessage.isNotBlank() -> "ElevenLabs: $rawMessage"
            code == 401 -> "ElevenLabs rejected the API key"
            else -> "ElevenLabs error ($code)"
        }
        return ErrorDetail(status = status, message = message)
    }

    internal fun parseText(raw: String): String {
        val json = JSONObject(raw.ifBlank { "{}" })
        val text = json.optString("text", "")
        if (text.isNotBlank()) return text

        // Fallback: concatenate transcript segments if present.
        val segments = json.optJSONArray("segments") ?: json.optJSONArray("transcripts")
        if (segments != null) {
            val sb = StringBuilder()
            for (i in 0 until segments.length()) {
                val segment = segments.optJSONObject(i)
                val t = segment?.optString("text", "") ?: segments.optString(i, "")
                if (t.isNotBlank()) {
                    if (sb.isNotEmpty()) sb.append(' ')
                    sb.append(t.trim())
                }
            }
            if (sb.isNotEmpty()) return sb.toString()
        }
        return ""
    }
}
