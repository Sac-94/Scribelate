package com.sac.scribelate.api

import com.sac.scribelate.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * All-in-one audio transcription and translation via the Gemini Developer API
 * (requires only a Gemini API key).
 */
object GeminiTranslateApi {
    enum class Model(
        val id: String,
        val labelRes: Int,
        val shortLabelRes: Int,
        val summaryRes: Int,
    ) {
        FLASH_3_5_LITE(
            id = "gemini-3.5-flash-lite",
            labelRes = R.string.gemini_model_35_lite,
            shortLabelRes = R.string.gemini_model_35_lite_short,
            summaryRes = R.string.gemini_model_35_lite_desc,
        ),
        FLASH_3_8(
            id = "gemini-3.8-flash",
            labelRes = R.string.gemini_model_38_flash,
            shortLabelRes = R.string.gemini_model_38_flash_short,
            summaryRes = R.string.gemini_model_38_flash_desc,
        ),
        HYDROGEN_4(
            id = "gemini-4-hydrogen",
            labelRes = R.string.gemini_model_4_hydrogen,
            shortLabelRes = R.string.gemini_model_4_hydrogen_short,
            summaryRes = R.string.gemini_model_4_hydrogen_desc,
        ),
        NEON_4(
            id = "gemini-4-neon",
            labelRes = R.string.gemini_model_4_neon,
            shortLabelRes = R.string.gemini_model_4_neon_short,
            summaryRes = R.string.gemini_model_4_neon_desc,
        );

        companion object {
            val DEFAULT = FLASH_3_5_LITE

            fun fromId(id: String?): Model {
                val trimmed = id?.trim().orEmpty()
                return entries.firstOrNull { it.id == trimmed } ?: DEFAULT
            }
        }
    }

    internal const val DEFAULT_MODEL_ID = "gemini-3.5-flash-lite"
    private const val BASE_URL = "https://generativelanguage.googleapis.com"
    private const val FILES_UPLOAD_ENDPOINT = "$BASE_URL/upload/v1beta/files"
    private const val INLINE_MAX_BYTES = 14L * 1024L * 1024L

    internal fun endpointFor(modelId: String): String {
        val resolved = Model.fromId(modelId).id
        return "$BASE_URL/v1beta/models/$resolved:generateContent"
    }

    data class Result(
        val transcript: String,
        val translation: String,
    )

    class ApiException(
        val statusCode: Int,
        val errorStatus: String?,
        message: String,
    ) : IOException(message)

    internal data class ErrorDetail(
        val status: String?,
        val message: String,
    )

    private val client = HttpClient.shared.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        .build()

    /**
     * Transcribes [audio] and translates it into [targetLanguageName] ([targetLanguageCode])
     * in a single multimodal Gemini call.
     */
    suspend fun transcribeAndTranslate(
        audio: File,
        fileName: String,
        mimeType: String?,
        apiKey: String,
        modelId: String = DEFAULT_MODEL_ID,
        sourceLanguageName: String? = null,
        targetLanguageName: String = "English",
        targetLanguageCode: String = "en",
    ): Result = withContext(Dispatchers.IO) {
        val resolvedMimeType = ElevenLabsApi.audioMediaType(fileName, mimeType)
        var uploadedFileName: String? = null
        try {
            val mediaPart = if (audio.length() <= INLINE_MAX_BYTES) {
                val encoded = Base64.getEncoder().encodeToString(audio.readBytes())
                JSONObject().put(
                    "inline_data",
                    JSONObject()
                        .put("mime_type", resolvedMimeType)
                        .put("data", encoded),
                )
            } else {
                val (fileUri, resourceName) = uploadViaFilesApi(audio, fileName, resolvedMimeType, apiKey)
                uploadedFileName = resourceName
                JSONObject().put(
                    "file_data",
                    JSONObject()
                        .put("mime_type", resolvedMimeType)
                        .put("file_uri", fileUri),
                )
            }

            val sourceHint = sourceLanguageName
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { "The spoken audio is expected to be in $it. " }
                ?: "Auto-detect the spoken language. "

            val systemPrompt =
                "You are a precise speech-to-text transcriber and translator. " +
                    sourceHint +
                    "Transcribe all spoken words faithfully with natural punctuation and paragraph breaks, " +
                    "without adding speaker labels or non-speech tags like (laughter). " +
                    "Then translate the transcript into $targetLanguageName ($targetLanguageCode), preserving paragraph breaks. " +
                    "If the spoken audio is already in $targetLanguageName, set translation to an empty string. " +
                    "If no intelligible speech is present in the audio, set both transcript and translation to empty strings."

            val responseSchema = JSONObject()
                .put("type", "OBJECT")
                .put(
                    "properties",
                    JSONObject()
                        .put("transcript", JSONObject().put("type", "STRING"))
                        .put("translation", JSONObject().put("type", "STRING")),
                )
                .put(
                    "required",
                    JSONArray().put("transcript").put("translation"),
                )

            val jsonBody = JSONObject().apply {
                put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", systemPrompt)),
                    ),
                )
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray()
                                .put(JSONObject().put("text", "Transcribe and translate this audio."))
                                .put(mediaPart),
                        ),
                    ),
                )
                put(
                    "generationConfig",
                    JSONObject()
                        .put("responseMimeType", "application/json")
                        .put("responseSchema", responseSchema),
                )
            }

            val requestBody = jsonBody.toString()
                .toRequestBody("application/json; charset=utf-8".toMediaType())

            val request = Request.Builder()
                .url(endpointFor(modelId))
                .header("x-goog-api-key", apiKey)
                .post(requestBody)
                .build()

            client.newCall(request).await().use { response ->
                val body = response.body.string()
                if (!response.isSuccessful) {
                    val detail = parseErrorDetail(response.code, body)
                    throw ApiException(response.code, detail.status, detail.message)
                }
                parseTranscribeResult(body)
            }
        } finally {
            uploadedFileName?.let { deleteUploadedFile(it, apiKey) }
        }
    }

    private data class UploadedFile(val uri: String, val resourceName: String)

    private suspend fun uploadViaFilesApi(
        audio: File,
        displayName: String,
        mimeType: String,
        apiKey: String,
    ): UploadedFile {
        val startBody = JSONObject()
            .put("file", JSONObject().put("display_name", displayName))
            .toString()
            .toRequestBody("application/json; charset=utf-8".toMediaType())

        val startRequest = Request.Builder()
            .url(FILES_UPLOAD_ENDPOINT)
            .header("x-goog-api-key", apiKey)
            .header("X-Goog-Upload-Protocol", "resumable")
            .header("X-Goog-Upload-Command", "start")
            .header("X-Goog-Upload-Header-Content-Length", audio.length().toString())
            .header("X-Goog-Upload-Header-Content-Type", mimeType)
            .post(startBody)
            .build()

        val uploadUrl = client.newCall(startRequest).await().use { response ->
            val raw = response.body.string()
            if (!response.isSuccessful) {
                val detail = parseErrorDetail(response.code, raw)
                throw ApiException(response.code, detail.status, detail.message)
            }
            response.header("X-Goog-Upload-URL")
                ?.takeIf { it.isNotBlank() }
                ?: throw IOException("Gemini upload did not return an upload URL")
        }

        val uploadRequest = Request.Builder()
            .url(uploadUrl)
            .header("X-Goog-Upload-Offset", "0")
            .header("X-Goog-Upload-Command", "upload, finalize")
            .post(audio.asRequestBody(mimeType.toMediaType()))
            .build()

        return client.newCall(uploadRequest).await().use { response ->
            val raw = response.body.string()
            if (!response.isSuccessful) {
                val detail = parseErrorDetail(response.code, raw)
                throw ApiException(response.code, detail.status, detail.message)
            }
            val fileObj = JSONObject(raw).optJSONObject("file")
            val uri = fileObj?.optString("uri").orEmpty()
            val name = fileObj?.optString("name").orEmpty()
            val state = fileObj?.optString("state").orEmpty()
            if (uri.isBlank()) throw IOException("Gemini upload did not return a file URI")
            if (state == "PROCESSING" && name.isNotBlank()) {
                waitUntilFileActive(name, apiKey)
            }
            UploadedFile(uri = uri, resourceName = name)
        }
    }

    private suspend fun waitUntilFileActive(resourceName: String, apiKey: String) {
        repeat(8) {
            delay(500.milliseconds)
            val request = Request.Builder()
                .url("$BASE_URL/v1beta/$resourceName")
                .header("x-goog-api-key", apiKey)
                .get()
                .build()
            val state = client.newCall(request).await().use { response ->
                val raw = response.body.string()
                if (!response.isSuccessful) {
                    val detail = parseErrorDetail(response.code, raw)
                    throw ApiException(response.code, detail.status, detail.message)
                }
                JSONObject(raw).optString("state")
            }
            when (state) {
                "ACTIVE", "" -> return
                "FAILED" -> throw IOException("Gemini failed to process the uploaded audio file")
            }
        }
    }

    private suspend fun deleteUploadedFile(resourceName: String, apiKey: String) {
        if (resourceName.isBlank()) return
        try {
            val request = Request.Builder()
                .url("$BASE_URL/v1beta/$resourceName")
                .header("x-goog-api-key", apiKey)
                .delete()
                .build()
            client.newCall(request).await().close()
        } catch (_: Exception) {
            // Best-effort cleanup; Gemini automatically expires uploaded files after 48h.
        }
    }

    internal fun parseTranscribeResult(raw: String): Result {
        val text = parseCandidateText(raw)
        val cleaned = stripCodeFence(text)
        val json = JSONObject(cleaned)
        return Result(
            transcript = json.optString("transcript").trim(),
            translation = json.optString("translation").trim(),
        )
    }

    internal fun parseCandidateText(raw: String): String {
        val json = JSONObject(raw.ifBlank { "{}" })
        val candidates = json.optJSONArray("candidates")
        if ((candidates != null) && (candidates.length() > 0)) {
            val first = candidates.optJSONObject(0)
            val parts = first?.optJSONObject("content")?.optJSONArray("parts")
            if (parts != null) {
                val sb = StringBuilder()
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    if (part.optBoolean("thought", false)) continue
                    val partText = part.optString("text")
                    if (partText.isNotEmpty()) sb.append(partText)
                }
                val result = sb.toString().trim()
                if (result.isNotEmpty()) return result
            }
            val finishReason = first?.optString("finishReason").orEmpty()
            if (finishReason.isNotBlank() && (finishReason != "STOP")) {
                throw Exception("Gemini stopped ($finishReason)")
            }
        }
        val blockReason = json.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
        if (blockReason.isNotBlank()) {
            throw Exception("Gemini blocked request ($blockReason)")
        }
        throw Exception("No result from Gemini")
    }

    internal fun stripCodeFence(text: String): String {
        val trimmed = text.trim()
        if (!trimmed.startsWith("```")) return trimmed
        val firstNewline = trimmed.indexOf('\n')
        val lastFence = trimmed.lastIndexOf("```")
        return if ((firstNewline > 0) && (lastFence > firstNewline)) {
            trimmed.substring(firstNewline + 1, lastFence).trim()
        } else {
            trimmed
        }
    }

    internal fun parseErrorMessage(code: Int, raw: String): String =
        parseErrorDetail(code, raw).message

    internal fun parseErrorDetail(code: Int, raw: String): ErrorDetail {
        val errorObj = try {
            JSONObject(raw).optJSONObject("error")
        } catch (_: Exception) {
            null
        }
        val apiMessage = errorObj?.optString("message").orEmpty()
        val status = errorObj?.optString("status").orEmpty().ifBlank { null }
        val message = when {
            (code == 401) || (code == 403) || (status == "API_KEY_INVALID") ||
                (status == "INVALID_ARGUMENT" && apiMessage.contains("API key", ignoreCase = true)) ->
                apiMessage.ifBlank { "Invalid Gemini API key" }
            code == 429 -> apiMessage.ifBlank { "Gemini rate limit or quota exceeded" }
            apiMessage.isNotBlank() -> apiMessage
            else -> "Gemini API error ($code)"
        }
        return ErrorDetail(status = status, message = message)
    }
}
