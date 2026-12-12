package com.example.screenshotorganizer

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.screenshotorganizer.data.OrganizerRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

class OrganizerViewModel(application: Application) : AndroidViewModel(application) {
    val repository = OrganizerRepository(application)
    val screenshots = repository.items.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status.asStateFlow()
    fun message(value: String) { _status.value = value }
    fun scan() {
        viewModelScope.launch {
            _status.value = "Scanning screenshots…"
            try {
                repository.scan()
                _status.value = "Scan complete"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _status.value = "Scan failed: ${e.localizedMessage}"
            }
        }
    }
}
