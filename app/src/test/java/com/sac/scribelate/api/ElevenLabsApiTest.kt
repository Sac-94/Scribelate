package com.sac.scribelate.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ElevenLabsApiTest {

    @Test
    fun parseText_readsPrimaryTextField() {
        val raw = """{"language_code":"en","text":"Hello from Scribelate"}"""
        assertEquals("Hello from Scribelate", ElevenLabsApi.parseText(raw))
    }

    @Test
    fun parseText_fallsBackToSegments() {
        val raw = """{"segments":[{"text":" First "},{"text":"second."}]}"""
        assertEquals("First second.", ElevenLabsApi.parseText(raw))
    }

    @Test
    fun parseErrorDetail_extractsQuotaStatusAndMessage() {
        val raw = """{"detail":{"status":"quota_exceeded","message":"Monthly quota exceeded"}}"""
        val detail = ElevenLabsApi.parseErrorDetail(401, raw)
        assertEquals("quota_exceeded", detail.status)
        assertEquals("ElevenLabs: Monthly quota exceeded", detail.message)
    }

    @Test
    fun parseErrorDetail_handlesEmpty401Body() {
        val detail = ElevenLabsApi.parseErrorDetail(401, "")
        assertNull(detail.status)
        assertEquals("ElevenLabs rejected the API key", detail.message)
    }

    @Test
    fun audioMediaType_stripsMimeParametersAndUsesExtension() {
        assertEquals("audio/ogg", ElevenLabsApi.audioMediaType("voice.opus", "audio/mpeg"))
        assertEquals("audio/ogg", ElevenLabsApi.audioMediaType("recording", "audio/ogg; codecs=opus"))
        assertEquals("audio/3gpp", ElevenLabsApi.audioMediaType("voice.3gp", null))
        assertEquals("audio/amr", ElevenLabsApi.audioMediaType("note.amr", null))
        assertEquals("audio/mpeg", ElevenLabsApi.audioMediaType("unknown", null))
    }
}
