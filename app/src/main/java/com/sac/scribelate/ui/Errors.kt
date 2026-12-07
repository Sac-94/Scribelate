package com.sac.scribelate.ui

import android.content.Context
import com.sac.scribelate.R
import com.sac.scribelate.data.TranscribeException

/** The sentence shown to the person for a failed transcription. */
fun TranscribeException.userMessage(context: Context): String = when (kind) {
    TranscribeException.Kind.MISSING_KEY -> context.getString(
        if (engine == TranscribeException.Engine.GEMINI) {
            R.string.error_no_gemini_key
        } else {
            R.string.error_no_key
        },
    )

    TranscribeException.Kind.BAD_KEY -> context.getString(
        if (engine == TranscribeException.Engine.GEMINI) {
            R.string.error_bad_gemini_key
        } else {
            R.string.error_bad_key
        },
    )

    TranscribeException.Kind.QUOTA_EXCEEDED ->
        message?.takeIf { it.isNotBlank() } ?: context.getString(
            if (engine == TranscribeException.Engine.GEMINI) {
                R.string.error_gemini_quota
            } else {
                R.string.error_quota
            },
        )

    TranscribeException.Kind.NO_AUDIO -> context.getString(R.string.error_no_audio)
    TranscribeException.Kind.NO_SPEECH -> context.getString(R.string.error_no_speech)
    TranscribeException.Kind.NETWORK -> context.getString(
        if (engine == TranscribeException.Engine.GEMINI) {
            R.string.error_gemini_network
        } else {
            R.string.error_network
        },
    )

    TranscribeException.Kind.UNREADABLE -> context.getString(R.string.error_read)
    TranscribeException.Kind.API,
    TranscribeException.Kind.UNKNOWN,
    ->
        message?.takeIf { it.isNotBlank() } ?: context.getString(R.string.error_generic)
}
