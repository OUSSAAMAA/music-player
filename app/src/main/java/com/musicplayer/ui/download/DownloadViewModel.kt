package com.musicplayer.ui.download

import androidx.lifecycle.ViewModel
import com.musicplayer.data.youtube.YouTubeDownloadRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject

@HiltViewModel
class DownloadViewModel @Inject constructor(
    private val repository: YouTubeDownloadRepository,
) : ViewModel() {

    val downloads = repository.downloads

    private val _url = MutableStateFlow("")
    val url = _url.asStateFlow()

    private val _inputError = MutableStateFlow<String?>(null)
    val inputError = _inputError.asStateFlow()

    fun setUrl(value: String) {
        _url.value = value
        _inputError.value = null
    }

    /** Returns true if a download was started. */
    fun submit(): Boolean {
        val text = _url.value.trim()
        if (text.isEmpty()) {
            _inputError.value = "Paste a YouTube link first"
            return false
        }
        return if (repository.enqueue(text)) {
            _url.value = ""
            true
        } else {
            _inputError.value = "That doesn't look like a YouTube video link"
            false
        }
    }

    fun retry(id: Long) = repository.retry(id)
    fun cancel(id: Long) = repository.cancel(id)
    fun clearFinished() = repository.clearFinished()
}
