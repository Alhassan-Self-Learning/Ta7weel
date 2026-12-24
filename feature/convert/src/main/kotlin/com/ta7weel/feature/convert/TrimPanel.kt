package com.ta7weel.feature.convert

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.RangeSliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ta7weel.core.designsystem.R as DesignR
import com.ta7weel.core.designsystem.component.QuietButton
import com.ta7weel.core.designsystem.component.RoundButton
import com.ta7weel.core.designsystem.component.SectionTitle
import com.ta7weel.core.designsystem.format.rememberValueFormatter
import com.ta7weel.core.designsystem.theme.Spacing
import com.ta7weel.engine.api.MediaInfo
import com.ta7weel.engine.api.Trim

/**
 * Chooses the part of a video or sound to keep. Null keeps everything.
 *
 * The line of time runs from left to right in Arabic as well, as in every player on Android and in the video
 * itself. The words around it follow the language.
 */
@Composable
internal fun TrimPanel(
    info: MediaInfo,
    trim: Trim?,
    playback: Playback,
    onTrim: (Trim?) -> Unit,
    modifier: Modifier = Modifier
) {
    val length = checkNotNull(info.durationMs)
    val format = rememberValueFormatter()
    // While a handle moves, only the picture follows. The choice changes when it is let go.
    val handles = remember(trim, length) {
        RangeSliderState(
            startValue = (trim?.startMs ?: 0).toFloat(),
            endValue = (trim?.endMs ?: length).toFloat(),
            trackRange = 0f..length.toFloat()
        )
    }
    val start = handles.startValue.toLong()
    val end = handles.endValue.toLong()

    fun choose(newStart: Long, newEnd: Long) = onTrim(
        Trim(newStart, newEnd.takeIf { it < length }).takeIf { newStart > 0 || newEnd < length }
    )

    /** The handles keep a distance, so that there is always something left. */
    fun move(newStart: Float, newEnd: Float): Boolean {
        if (newEnd - newStart < SHORTEST_MS) return false
        val moved = if (newStart != handles.startValue) newStart else newEnd
        handles.startValue = newStart
        handles.endValue = newEnd
        playback.pause()
        playback.seek(moved.toLong())
        return true
    }

    Surface(modifier, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceBright) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(Spacing.l),
            verticalArrangement = Arrangement.spacedBy(Spacing.m)
        ) {
            SectionTitle(stringResource(R.string.convert_trim))
            if (info.hasPicture) VideoPicture(info, playback)
            if (playback.failed) {
                Text(stringResource(R.string.convert_no_preview), style = MaterialTheme.typography.bodyMedium)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (playback.isPlaying) {
                    RoundButton(DesignR.drawable.ic_pause, stringResource(R.string.convert_pause), playback::pause)
                } else {
                    RoundButton(DesignR.drawable.ic_resume, stringResource(R.string.convert_play), {
                        // Outside the part there is nothing to check, so it plays from its start.
                        if (playback.positionMs !in start until end) playback.seek(start)
                        playback.play(end)
                    })
                }
                Text(
                    stringResource(
                        R.string.convert_position,
                        format.exactDuration(playback.positionMs),
                        format.exactDuration(length)
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Box {
                    RangeSlider(
                        state = handles,
                        onValueChange = { move(it.start, it.endInclusive) },
                        onValueChangeFinished = { choose(handles.startValue.toLong(), handles.endValue.toLong()) },
                        // It would read its handles as numbers of milliseconds.
                        modifier = Modifier.fillMaxWidth().clearAndSetSemantics {}
                    )
                    Row(Modifier.matchParentSize()) {
                        SpokenHandle(stringResource(R.string.convert_trim_from), start, length) {
                            if (move(it, handles.endValue)) choose(handles.startValue.toLong(), end)
                        }
                        SpokenHandle(stringResource(R.string.convert_trim_to), end, length) {
                            if (move(handles.startValue, it)) choose(start, handles.endValue.toLong())
                        }
                    }
                }
            }
            Text(
                stringResource(
                    R.string.convert_trim_part,
                    format.exactDuration(start),
                    format.exactDuration(end),
                    format.exactDuration(end - start)
                ),
                style = MaterialTheme.typography.titleMedium
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                verticalArrangement = Arrangement.spacedBy(Spacing.s)
            ) {
                QuietButton(stringResource(R.string.convert_trim_start), {
                    val here = playback.positionMs.coerceIn(0, length - SHORTEST_MS)
                    choose(here, if (end - here >= SHORTEST_MS) end else length)
                })
                QuietButton(stringResource(R.string.convert_trim_end), {
                    val here = playback.positionMs.coerceIn(SHORTEST_MS, length)
                    choose(if (here - start >= SHORTEST_MS) start else 0, here)
                })
                if (trim != null) QuietButton(stringResource(R.string.convert_trim_all), { onTrim(null) })
            }
        }
    }
}

/** What TalkBack finds in place of a handle: its name, its time, and the volume keys move it. Fingers go through it. */
@Composable
private fun RowScope.SpokenHandle(name: String, time: Long, length: Long, onMove: (Float) -> Unit) {
    val spoken = rememberValueFormatter().exactDuration(time)
    Box(
        Modifier.weight(1f).fillMaxHeight().semantics {
            contentDescription = name
            stateDescription = spoken
            progressBarRangeInfo = ProgressBarRangeInfo(time.toFloat(), 0f..length.toFloat())
            setProgress {
                onMove(it.coerceIn(0f, length.toFloat()))
                true
            }
        }
    )
}

@Composable
private fun VideoPicture(info: MediaInfo, playback: Playback) = Box(
    modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(Color.Black),
    contentAlignment = Alignment.Center
) {
    // An upright video would push everything else off the screen.
    Box(
        Modifier.heightIn(max = 220.dp)
            .aspectRatio(info.width.toFloat() / info.height, matchHeightConstraintsFirst = info.height > info.width)
    ) {
        playback.Picture(Modifier)
    }
}

/** Shorter than this, some phones make a file without a picture. */
internal const val SHORTEST_MS = 500L
