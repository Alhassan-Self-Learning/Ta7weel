package com.ta7weel.feature.convert

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ta7weel.core.files.InputFile
import com.ta7weel.core.jobs.JobSystem
import com.ta7weel.core.jobs.NewJob
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Where the start of a conversion is. */
internal sealed interface Starting {
    data object NotYet : Starting

    /** The files are being opened. The screen has to stay until that is done. */
    data object Busy : Starting

    /** The job system has everything it needs, and the screen may close. */
    data class Done(val title: String) : Starting
}

@HiltViewModel
internal class ConvertViewModel @Inject constructor(private val jobs: JobSystem) : ViewModel() {
    private val current = MutableStateFlow<Starting>(Starting.NotYet)
    val starting: StateFlow<Starting> = current.asStateFlow()

    /** A second tap while the first is being handled does nothing. */
    fun start(title: String, files: List<InputFile>, target: FileFormat, options: ConversionOptions) {
        if (current.value != Starting.NotYet) return
        current.value = Starting.Busy
        viewModelScope.launch {
            jobs.submit(
                title,
                files.map {
                    NewJob(
                        kind = JobKind.Conversion,
                        inputName = it.name,
                        inputSize = it.size,
                        sourceFormat = it.format,
                        targetFormat = target,
                        options = options.toJson(),
                        copyOf = it
                    )
                }
            )
            current.value = Starting.Done(title)
        }
    }

    /** Call when the screen has reacted, so that the next files can be started. */
    fun seen() {
        current.value = Starting.NotYet
    }
}
