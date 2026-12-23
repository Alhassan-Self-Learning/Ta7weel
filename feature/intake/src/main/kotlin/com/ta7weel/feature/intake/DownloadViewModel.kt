package com.ta7weel.feature.intake

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ta7weel.core.jobs.NewJob
import com.ta7weel.core.model.FileFormat
import com.ta7weel.core.model.JobKind
import com.ta7weel.core.settings.SettingsStore
import com.ta7weel.engine.api.ConversionOptions
import com.ta7weel.engine.api.ConversionPlanner
import com.ta7weel.engine.api.DownloadOptions
import com.ta7weel.engine.api.Offer
import com.ta7weel.source.api.Link
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

/** Hands a link to the job system. The site is first contacted when the job runs. */
@HiltViewModel
internal class DownloadViewModel @Inject constructor(
    private val starter: DownloadStarter,
    private val planner: ConversionPlanner,
    private val settings: SettingsStore
) : ViewModel() {
    val showsRights: Boolean = starter.showsRights
    val started: StateFlow<String?> = starter.started

    /** Known from the name alone, because the site is only contacted after the user's yes. */
    suspend fun targetsFor(name: String): List<FileFormat> {
        val source = FileFormat.fromName(name) ?: return emptyList()
        return (planner.offer(listOf(source)) as? Offer.Targets)?.formats.orEmpty() - source
    }

    /** With a [target], the file is converted as soon as it is there, and only the result is saved. */
    fun start(link: Link, name: String, isPrivate: Boolean, target: FileFormat? = null) {
        starter.start(viewModelScope, name) {
            val conversion = target?.let {
                NewJob(
                    kind = JobKind.Conversion,
                    inputName = name,
                    options = ConversionOptions(keepLocation = settings.settings.first().keepLocation).toJson(),
                    sourceFormat = FileFormat.fromName(name),
                    targetFormat = it,
                    isPrivate = isPrivate
                )
            }
            val job = NewJob(
                kind = JobKind.Download,
                inputName = name,
                sourceLink = link.address,
                options = DownloadOptions(allowHttp = !link.isSecure).toJson(),
                isPrivate = isPrivate,
                then = conversion
            )
            listOf(job)
        }
    }

    fun seen() = starter.seen()
}
