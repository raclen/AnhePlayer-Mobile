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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import com.dd3boh.outertune.constants.BluetoothLyricsEnabledKey
import com.dd3boh.outertune.constants.BluetoothLyricsIncludeTranslationKey
import com.dd3boh.outertune.constants.BluetoothLyricsModeKey
import com.dd3boh.outertune.constants.BluetoothLyricsOnlyWhenBluetoothConnectedKey
import com.dd3boh.outertune.playback.BluetoothLyricsMode
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.utils.rememberPreference

internal fun bluetoothLyricsSummary(
    enabled: Boolean,
    modeRaw: String,
    onlyWhenBluetoothConnected: Boolean,
): String {
    if (!enabled) return "已关闭"
    val modeLabel = when (BluetoothLyricsMode.fromStoredValue(modeRaw)) {
        BluetoothLyricsMode.TITLE -> "歌名栏"
        BluetoothLyricsMode.ARTIST -> "歌手栏"
    }
    return if (onlyWhenBluetoothConnected) {
        "已开启 · $modeLabel"
    } else {
        "已开启 · $modeLabel（始终推送）"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BluetoothLyricsDialog(
    onDismiss: () -> Unit,
) {
    var enabled by rememberPreference(BluetoothLyricsEnabledKey, defaultValue = false)
    var modeRaw by rememberPreference(BluetoothLyricsModeKey, defaultValue = BluetoothLyricsMode.TITLE.name)
    var onlyWhenBtConnected by rememberPreference(BluetoothLyricsOnlyWhenBluetoothConnectedKey, defaultValue = true)
    var includeTranslation by rememberPreference(BluetoothLyricsIncludeTranslationKey, defaultValue = false)
    val selectedMode = BluetoothLyricsMode.fromStoredValue(modeRaw)

    AlertDialog(
        modifier = Modifier.standardDialogModifier(),
        properties = StandardDialogProperties,
        shape = AppShapes.Large,
        containerColor = AppStyle.surfaces.sheetBackground,
        tonalElevation = 0.dp,
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.bluetooth_lyrics_title)) },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.ok))
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                BluetoothLyricsSwitchRow(
                    title = stringResource(R.string.bluetooth_lyrics_description),
                    checked = enabled,
                    onCheckedChange = { enabled = it },
                )

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Spacer(Modifier.height(12.dp))

                Text(
                    text = stringResource(R.string.bluetooth_lyrics_mode_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                    },
                )
                Spacer(Modifier.height(8.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    listOf(
                        BluetoothLyricsMode.TITLE to R.string.bluetooth_lyrics_mode_title,
                        BluetoothLyricsMode.ARTIST to R.string.bluetooth_lyrics_mode_artist,
                    ).forEach { (mode, labelRes) ->
                        val selected = selectedMode == mode
                        FilterChip(
                            selected = selected,
                            enabled = enabled,
                            onClick = { modeRaw = mode.name },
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
                            label = { Text(stringResource(labelRes)) },
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(
                        when (selectedMode) {
                            BluetoothLyricsMode.TITLE -> R.string.bluetooth_lyrics_mode_title_hint
                            BluetoothLyricsMode.ARTIST -> R.string.bluetooth_lyrics_mode_artist_hint
                        }
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(Modifier.height(14.dp))

                BluetoothLyricsSwitchRow(
                    title = stringResource(R.string.bluetooth_lyrics_only_bt_title),
                    subtitle = stringResource(R.string.bluetooth_lyrics_only_bt_desc),
                    checked = onlyWhenBtConnected,
                    enabled = enabled,
                    onCheckedChange = { onlyWhenBtConnected = it },
                )

                Spacer(Modifier.height(10.dp))

                BluetoothLyricsSwitchRow(
                    title = stringResource(R.string.bluetooth_lyrics_translation_title),
                    subtitle = stringResource(R.string.bluetooth_lyrics_translation_desc),
                    checked = includeTranslation,
                    enabled = enabled,
                    onCheckedChange = { includeTranslation = it },
                )

                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.bluetooth_lyrics_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

@Composable
private fun BluetoothLyricsSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    val contentAlpha = if (enabled) 1f else 0.5f
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
            )
            if (!subtitle.isNullOrEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
                )
            }
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
        )
    }
}
