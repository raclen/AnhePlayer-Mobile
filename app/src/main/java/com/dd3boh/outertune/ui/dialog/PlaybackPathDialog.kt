package com.dd3boh.outertune.ui.dialog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.dd3boh.outertune.R
import com.dd3boh.outertune.models.PlaybackPathFailure
import com.dd3boh.outertune.models.PlaybackPathState
import com.dd3boh.outertune.models.PlaybackPathStatus
import com.dd3boh.outertune.models.PlaybackPathStep
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle

@Composable
fun PlaybackPathDialog(
    state: PlaybackPathState,
    mediaId: String,
    isPlaying: Boolean,
    playbackState: Int,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        modifier = Modifier.standardDialogModifier(),
        properties = StandardDialogProperties,
        shape = AppShapes.Large,
        containerColor = AppStyle.surfaces.sheetBackground,
        tonalElevation = 0.dp,
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.playback_path)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.dismiss)) } },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (state.mediaId != mediaId) {
                    Text(stringResource(R.string.playback_path_changed))
                } else {
                    Text(
                        text = state.currentPlatform?.let {
                            stringResource(if (isPlaying) R.string.playback_path_current else R.string.playback_path_selected, it.displayName)
                        } ?: stringResource(R.string.playback_path_unconfirmed),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(stringResource(R.string.playback_path_original, state.originalPlatform.displayName))
                    HorizontalDivider(
                        thickness = Dp.Hairline,
                        color = AppStyle.surfaces.hairlineColor,
                    )
                    Text(stringResource(R.string.playback_path_history), style = MaterialTheme.typography.labelLarge)
                    if (state.steps.isEmpty()) Text(stringResource(R.string.playback_path_empty))
                    state.steps.forEach { step -> PlaybackPathRow(step, isPlaying, playbackState) }
                    state.defaultSourceSaved?.let { saved ->
                        Text(if (saved) "已将起播成功的音源保存为默认音源" else "当前音源已起播，但默认音源保存失败",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                    }
                    Text(
                        text = stringResource(R.string.playback_path_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
    )
}

@Composable
private fun PlaybackPathRow(step: PlaybackPathStep, isPlaying: Boolean, playbackState: Int) {
    val pending = step.status in setOf(PlaybackPathStatus.SEARCHING, PlaybackPathStatus.RESOLVING, PlaybackPathStatus.LOADING)
    val color = when (step.status) {
        PlaybackPathStatus.FAILED -> MaterialTheme.colorScheme.error
        PlaybackPathStatus.PLAYING, PlaybackPathStatus.PAUSED -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (pending) {
            CircularProgressIndicator(modifier = Modifier.padding(top = 3.dp).size(20.dp), strokeWidth = 2.dp)
        } else {
            Icon(
                imageVector = when (step.status) {
                    PlaybackPathStatus.FAILED -> Icons.Rounded.ErrorOutline
                    PlaybackPathStatus.PLAYING, PlaybackPathStatus.PAUSED -> Icons.Rounded.CheckCircle
                    else -> Icons.Rounded.RadioButtonUnchecked
                },
                contentDescription = null,
                tint = color,
                modifier = Modifier.padding(top = 2.dp).size(22.dp),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(listOfNotNull(step.sourceLabel, step.platform.displayName.takeUnless {
                step.platform == com.dd3boh.outertune.models.PlaybackPlatform.UNKNOWN && step.sourceId != null
            }).joinToString(" · "), style = MaterialTheme.typography.titleSmall)
            val label = when (step.status) {
                PlaybackPathStatus.SEARCHING -> R.string.playback_path_searching
                PlaybackPathStatus.RESOLVING -> R.string.playback_path_resolving
                PlaybackPathStatus.LOADING -> R.string.playback_path_loading
                PlaybackPathStatus.PLAYING -> when {
                    isPlaying -> R.string.playback_path_playing
                    playbackState == Player.STATE_BUFFERING -> R.string.playback_path_buffering
                    playbackState == Player.STATE_ENDED -> R.string.playback_path_ended
                    else -> R.string.playback_path_paused
                }
                PlaybackPathStatus.PAUSED -> R.string.playback_path_paused
                PlaybackPathStatus.FAILED -> R.string.playback_path_failed
                PlaybackPathStatus.NO_MATCH -> R.string.playback_path_no_match
                PlaybackPathStatus.CANCELLED -> R.string.playback_path_cancelled
            }
            Text(stringResource(label), color = color, style = MaterialTheme.typography.bodyMedium)
            if (step.failures.isNotEmpty()) {
                val failures = step.failures.map { failure ->
                    when (failure) {
                        PlaybackPathFailure.INITIALIZE -> "音源初始化失败"
                        PlaybackPathFailure.SEARCH -> stringResource(R.string.playback_path_failure_search)
                        PlaybackPathFailure.RESOLVE -> stringResource(R.string.playback_path_failure_resolve)
                        PlaybackPathFailure.MEDIA -> stringResource(R.string.playback_path_failure_media)
                        PlaybackPathFailure.INCOMPLETE -> "音频为试听或不完整片段"
                        PlaybackPathFailure.STARTUP_TIMEOUT -> stringResource(R.string.playback_path_failure_startup)
                        PlaybackPathFailure.STALL_TIMEOUT -> stringResource(R.string.playback_path_failure_stall)
                    }
                }.joinToString("、")
                Text(stringResource(R.string.playback_path_previous_failures, failures),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
