package com.dd3boh.outertune.ui.dialog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.AudioFadeDurationMsKey
import com.dd3boh.outertune.constants.AudioFadeEnabledKey
import com.dd3boh.outertune.playback.AudioFadeMath
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.utils.rememberPreference

internal fun audioFadeSummary(enabled: Boolean, durationMs: Int): String =
    if (enabled) "${AudioFadeMath.sanitizeDurationMs(durationMs)} 毫秒" else "已关闭"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioFadeDialog(
    onDismiss: () -> Unit,
) {
    var fadeEnabled by rememberPreference(AudioFadeEnabledKey, defaultValue = AudioFadeMath.DEFAULT_ENABLED)
    var fadeDurationMs by rememberPreference(AudioFadeDurationMsKey, defaultValue = AudioFadeMath.DEFAULT_DURATION_MS)
    val selectedDuration = AudioFadeMath.sanitizeDurationMs(fadeDurationMs)

    AlertDialog(
        modifier = Modifier.standardDialogModifier(),
        properties = StandardDialogProperties,
        shape = AppShapes.Large,
        containerColor = AppStyle.surfaces.sheetBackground,
        tonalElevation = 0.dp,
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.audio_fade_title)) },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.ok))
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.audio_fade_description),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = fadeEnabled,
                        onCheckedChange = { fadeEnabled = it },
                    )
                }

                Spacer(Modifier.height(12.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    AudioFadeMath.DURATION_OPTIONS_MS.forEach { optionMs ->
                        val selected = selectedDuration == optionMs
                        FilterChip(
                            selected = selected,
                            enabled = fadeEnabled,
                            onClick = { fadeDurationMs = optionMs },
                            leadingIcon = if (selected) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            } else {
                                null
                            },
                            label = { Text("$optionMs 毫秒") },
                        )
                    }
                }
            }
        },
    )
}
