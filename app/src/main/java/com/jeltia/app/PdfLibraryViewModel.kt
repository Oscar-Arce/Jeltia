package com.jeltia.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * Holds the state of a PDF analysis so it survives configuration changes
 * (screen rotation) and Activity lifecycle transitions (background/foreground).
 *
 * The UI collects [analysisState] inside repeatOnLifecycle(STARTED), which
 * means coroutines are automatically paused when the Activity is stopped and
 * resumed when it comes back — preventing the BottomSheet crash on onStop.
 */
class PdfLibraryViewModel : ViewModel() {

    sealed class AnalysisState {
        object Idle : AnalysisState()
        data class Analyzing(val file: File, val position: Int) : AnalysisState()
        data class Success(val file: File, val position: Int, val result: AnalysisResult) : AnalysisState()
        data class Error(val position: Int, val message: String) : AnalysisState()
    }

    private val _analysisState = MutableStateFlow<AnalysisState>(AnalysisState.Idle)
    val analysisState: StateFlow<AnalysisState> = _analysisState.asStateFlow()

    fun analyze(file: File, position: Int) {
        if (_analysisState.value is AnalysisState.Analyzing) return   // already in progress

        _analysisState.value = AnalysisState.Analyzing(file, position)

        viewModelScope.launch {
            try {
                val result = AnalysisService.analyze(file)
                _analysisState.value = AnalysisState.Success(file, position, result)
            } catch (e: AnalysisException) {
                _analysisState.value = AnalysisState.Error(position, e.message ?: "Error desconocido")
            }
        }
    }

    /** Call after the UI has consumed a terminal state (Success / Error). */
    fun resetState() {
        _analysisState.value = AnalysisState.Idle
    }
}
