package com.sac.scribelate

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sac.scribelate.data.Settings
import com.sac.scribelate.data.TranscribeException
import com.sac.scribelate.data.Transcriber
import com.sac.scribelate.data.transcribeAll
import com.sac.scribelate.util.AudioCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Holds the main screen's selected files, transcription job, and UI state so rotating the
 * device or switching Light/Dark theme never cancels an active upload or loses results.
 */
class MainViewModel(application: Application) : AndroidViewModel(application) {

    sealed interface State {
        data object Idle : State
        data class Working(val current: Int, val total: Int) : State
        data class Done(
            val transcript: String,
            val translation: String?,
            val translationError: String?,
        ) : State
        data class Failed(val error: TranscribeException) : State
    }

    private val settings = Settings(application)
    private val transcriber = Transcriber(application, settings)

    private val mutableState = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = mutableState.asStateFlow()

    private val mutableFileLabel = MutableStateFlow<String?>(null)
    val fileLabel: StateFlow<String?> = mutableFileLabel.asStateFlow()

    private var selectedUris: List<Uri> = emptyList()
    private var job: Job? = null
    var reopenSettingsOnCreate: Boolean = false

    val hasSelectedFiles: Boolean
        get() = selectedUris.isNotEmpty()

    fun consumeReopenSettings(): Boolean {
        val reopen = reopenSettingsOnCreate
        reopenSettingsOnCreate = false
        return reopen
    }

    fun selectAndProcess(uris: List<Uri>) {
        if (uris.isEmpty()) return
        job?.cancel()
        selectedUris = uris.toList()
        viewModelScope.launch {
            val names = withContext(Dispatchers.IO) {
                uris.joinToString(", ") { AudioCache.displayName(getApplication(), it) }
            }
            mutableFileLabel.value = names
            process()
        }
    }

    /** Starts transcription for the currently selected files; returns false if none are selected. */
    fun process(): Boolean {
        if (job?.isActive == true) return true
        val uris = selectedUris
        if (uris.isEmpty()) return false

        mutableState.value = State.Working(1, uris.size)
        job = viewModelScope.launch {
            try {
                val batch = transcriber.transcribeAll(uris) { current, total ->
                    mutableState.value = State.Working(current, total)
                }
                mutableState.value = State.Done(
                    transcript = batch.transcript,
                    translation = batch.translation,
                    translationError = batch.translationError,
                )
            } catch (e: TranscribeException) {
                mutableState.value = State.Failed(e)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutableState.value = State.Failed(
                    TranscribeException(TranscribeException.Kind.UNKNOWN, e.message, e),
                )
            }
        }
        return true
    }

    fun retry() {
        process()
    }

    /** Cancels an active transcription while keeping the selected audio file ready. */
    fun cancelProcessing() {
        job?.cancel()
        job = null
        mutableState.value = State.Idle
    }

    fun clear() {
        job?.cancel()
        job = null
        selectedUris = emptyList()
        mutableFileLabel.value = null
        mutableState.value = State.Idle
    }

    fun showExternalResult(transcript: String, translation: String?, label: String) {
        job?.cancel()
        job = null
        selectedUris = emptyList()
        mutableFileLabel.value = label
        mutableState.value = State.Done(
            transcript = transcript,
            translation = translation?.ifBlank { null },
            translationError = null,
        )
    }

    companion object {
        val RETRYABLE = setOf(
            TranscribeException.Kind.NETWORK,
            TranscribeException.Kind.API,
            TranscribeException.Kind.UNREADABLE,
            TranscribeException.Kind.UNKNOWN,
        )
    }
}
