package com.sac.scribelate.data

import com.sac.scribelate.api.ElevenLabsApi
import com.sac.scribelate.api.GeminiTranslateApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriberClassificationTest {

    @Test
    fun invalidApiKey401_mapsToBadKey() {
        val ex = ElevenLabsApi.ApiException(401, "invalid_api_key", "ElevenLabs: Invalid API key")
        val classified = Transcriber.classifyApiException(ex)
        assertEquals(TranscribeException.Kind.BAD_KEY, classified.kind)
        assertEquals(TranscribeException.Engine.ELEVENLABS, classified.engine)
        assertTrue(classified.needsKey)
    }

    @Test
    fun quotaExceeded401_mapsToQuotaAndPreservesMessage() {
        val ex = ElevenLabsApi.ApiException(401, "quota_exceeded", "ElevenLabs: Quota exceeded")
        val classified = Transcriber.classifyApiException(ex)
        assertEquals(TranscribeException.Kind.QUOTA_EXCEEDED, classified.kind)
        assertEquals(TranscribeException.Engine.ELEVENLABS, classified.engine)
        assertFalse(classified.needsKey)
        assertEquals("ElevenLabs: Quota exceeded", classified.message)
    }

    @Test
    fun unusualActivity401_mapsToApiAndPreservesMessage() {
        val ex = ElevenLabsApi.ApiException(
            401,
            "detected_unusual_activity",
            "ElevenLabs: Unusual activity detected.",
        )
        val classified = Transcriber.classifyApiException(ex)
        assertEquals(TranscribeException.Kind.API, classified.kind)
        assertFalse(classified.needsKey)
        assertEquals("ElevenLabs: Unusual activity detected.", classified.message)
    }

    @Test
    fun missingPermissions401_mapsToApiWithActionableSettings() {
        val ex = ElevenLabsApi.ApiException(
            401,
            "missing_permissions",
            "ElevenLabs: Missing speech_to_text permission",
        )
        val classified = Transcriber.classifyApiException(ex)
        assertEquals(TranscribeException.Kind.API, classified.kind)
        assertTrue(classified.needsKey)
    }

    @Test
    fun geminiInvalidKey400_mapsToBadKeyWithGeminiEngine() {
        val ex = GeminiTranslateApi.ApiException(
            400,
            "INVALID_ARGUMENT",
            "API key not valid. Please pass a valid API key.",
        )
        val classified = Transcriber.classifyGeminiException(ex)
        assertEquals(TranscribeException.Kind.BAD_KEY, classified.kind)
        assertEquals(TranscribeException.Engine.GEMINI, classified.engine)
        assertTrue(classified.needsKey)
    }

    @Test
    fun geminiUnauthorized403_mapsToBadKeyWithGeminiEngine() {
        val ex = GeminiTranslateApi.ApiException(403, "PERMISSION_DENIED", "Forbidden")
        val classified = Transcriber.classifyGeminiException(ex)
        assertEquals(TranscribeException.Kind.BAD_KEY, classified.kind)
        assertEquals(TranscribeException.Engine.GEMINI, classified.engine)
        assertTrue(classified.needsKey)
    }

    @Test
    fun geminiRateLimit429_mapsToQuotaExceededWithGeminiEngine() {
        val ex = GeminiTranslateApi.ApiException(429, "RESOURCE_EXHAUSTED", "Quota exceeded")
        val classified = Transcriber.classifyGeminiException(ex)
        assertEquals(TranscribeException.Kind.QUOTA_EXCEEDED, classified.kind)
        assertEquals(TranscribeException.Engine.GEMINI, classified.engine)
        assertFalse(classified.needsKey)
    }

    @Test
    fun geminiServerError500_mapsToApiWithGeminiEngine() {
        val ex = GeminiTranslateApi.ApiException(500, "INTERNAL", "Internal error")
        val classified = Transcriber.classifyGeminiException(ex)
        assertEquals(TranscribeException.Kind.API, classified.kind)
        assertEquals(TranscribeException.Engine.GEMINI, classified.engine)
        assertFalse(classified.needsKey)
    }
}
