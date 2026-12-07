package com.sac.scribelate.api

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class GeminiTranslateApiTest {

    @Test
    fun parseTranscribeResult_parsesTranscriptAndTranslation() {
        val raw = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      { "text": "{\"transcript\":\"Bonjour tout le monde\",\"translation\":\"Hello everyone\"}" }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val result = GeminiTranslateApi.parseTranscribeResult(raw)
        assertEquals("Bonjour tout le monde", result.transcript)
        assertEquals("Hello everyone", result.translation)
    }

    @Test
    fun parseTranscribeResult_stripsMarkdownCodeFence() {
        val raw = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      { "text": "```json\n{\"transcript\":\"Hola\",\"translation\":\"Hello\"}\n```" }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val result = GeminiTranslateApi.parseTranscribeResult(raw)
        assertEquals("Hola", result.transcript)
        assertEquals("Hello", result.translation)
    }

    @Test
    fun parseTranscribeResult_handlesEmptySpeech() {
        val raw = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      { "text": "{\"transcript\":\"\",\"translation\":\"\"}" }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()
        val result = GeminiTranslateApi.parseTranscribeResult(raw)
        assertEquals("", result.transcript)
        assertEquals("", result.translation)
    }

    @Test
    fun parseErrorDetail_extractsStatusAndMessage() {
        val raw = """{"error":{"code":400,"message":"API key not valid.","status":"INVALID_ARGUMENT"}}"""
        val detail = GeminiTranslateApi.parseErrorDetail(400, raw)
        assertEquals("INVALID_ARGUMENT", detail.status)
        assertEquals("API key not valid.", detail.message)
    }

    @Test
    fun parseErrorMessage_handlesRateLimitAndNonJson() {
        assertEquals(
            "Gemini rate limit or quota exceeded",
            GeminiTranslateApi.parseErrorMessage(429, ""),
        )
        assertEquals(
            "Gemini API error (502)",
            GeminiTranslateApi.parseErrorMessage(502, "<html>bad gateway</html>"),
        )
        assertEquals(
            "Invalid Gemini API key",
            GeminiTranslateApi.parseErrorMessage(
                400,
                """{"error":{"code":400,"status":"API_KEY_INVALID"}}""",
            ),
        )
    }

    @Test
    fun parseCandidateText_reportsSafetyBlockOrFinishReason() {
        try {
            GeminiTranslateApi.parseCandidateText("""{"promptFeedback":{"blockReason":"SAFETY"}}""")
            fail("Expected exception")
        } catch (e: Exception) {
            assertEquals("Gemini blocked request (SAFETY)", e.message)
        }

        try {
            GeminiTranslateApi.parseCandidateText("""{"candidates":[{"finishReason":"RECITATION"}]}""")
            fail("Expected exception")
        } catch (e: Exception) {
            assertEquals("Gemini stopped (RECITATION)", e.message)
        }
    }
}
