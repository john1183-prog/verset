package com.johndev.verset.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Shared state for the bundled Bible resource bootstrap.
 * Failure is explicit so the reader can offer a retry instead of showing an
 * empty library as though the Bible had installed successfully.
 */
object BibleLoadState {
    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage

    fun setLoading(value: Boolean) {
        _isLoading.value = value
        if (value) _errorMessage.value = null
    }

    fun setError(message: String?) {
        _errorMessage.value = message?.take(240)
    }
}
