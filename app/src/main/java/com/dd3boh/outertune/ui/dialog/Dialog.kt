/*
 * Copyright (C) 2024 z-huang/InnerTune
 * Copyright (C) 2025 O⁠ute⁠rTu⁠ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.ui.dialog

import android.content.ClipData
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Error
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import com.dd3boh.outertune.LocalDownloadUtil
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.DialogCornerRadius
import com.dd3boh.outertune.constants.SNACKBAR_VERY_SHORT
import com.dd3boh.outertune.db.entities.FormatEntity
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.playback.AudioStreamDetails
import com.dd3boh.outertune.playback.DownloadedAudioDetails
import com.dd3boh.outertune.playback.readDownloadedAudioDetails
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.utils.fadingEdge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 统一弹窗窗口属性，禁用平台默认宽度以保证一致的水平边距与最大宽度约束。 */
internal val StandardDialogProperties = DialogProperties(usePlatformDefaultWidth = false)

/** 统一弹窗外边距与最大宽度限制，避免手机端铺满全宽或平板端过宽。 */
internal fun Modifier.standardDialogModifier(maxWidth: Dp = 460.dp): Modifier =
    this.padding(24.dp).widthIn(max = maxWidth)

@Composable
fun DefaultDialog(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    buttons: (@Composable RowScope.() -> Unit)? = null,
    horizontalAlignment: Alignment.Horizontal = Alignment.CenterHorizontally,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = StandardDialogProperties
    ) {
        Surface(
            modifier = Modifier.standardDialogModifier(maxWidth = 520.dp),
            shape = AppShapes.Large,
            color = AppStyle.surfaces.sheetBackground,
            border = AppStyle.hairlineBorder,
            tonalElevation = 0.dp,
            shadowElevation = 6.dp,
        ) {
            Column(
                horizontalAlignment = horizontalAlignment,
                modifier = modifier
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (icon != null) {
                    CompositionLocalProvider(LocalContentColor provides AlertDialogDefaults.iconContentColor) {
                        Box(
                            Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            icon()
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                }
                if (title != null) {
                    CompositionLocalProvider(LocalContentColor provides AlertDialogDefaults.titleContentColor) {
                        ProvideTextStyle(MaterialTheme.typography.headlineSmall) {
                            Box(
                                // Align the title to the center when an icon is present.
                                Modifier.align(if (icon == null) Alignment.Start else Alignment.CenterHorizontally)
                            ) {
                                title()
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                }

                content()

                if (buttons != null) {
                    Spacer(Modifier.height(24.dp))

                    Row(
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary) {
                            ProvideTextStyle(
                                value = MaterialTheme.typography.labelLarge
                            ) {
                                buttons()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ListDialog(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    maxWidth: Dp = 560.dp,
    showCancelButton: Boolean = false,
    content: LazyListScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = StandardDialogProperties
    ) {
        Surface(
            modifier = Modifier
                .padding(24.dp)
                .then(
                    if (!maxWidth.value.isNaN()) Modifier.widthIn(max = maxWidth)
                    else Modifier
                ),
            shape = AppShapes.Large,
            color = AppStyle.surfaces.sheetBackground,
            border = AppStyle.hairlineBorder,
            tonalElevation = 0.dp,
            shadowElevation = 6.dp,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = modifier.padding(vertical = 24.dp)
            ) {
                if (title != null || showCancelButton) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp)
                    ) {
                        Text(
                            text = title.orEmpty(),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (showCancelButton) {
                            TextButton(onClick = onDismiss) {
                                Text(stringResource(android.R.string.cancel))
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
                val lazyListState = rememberLazyListState()
                LazyColumn(
                    state = lazyListState,
                    content = content
                )
            }
        }
    }
}

@Composable
fun TextFieldDialog(
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    initialTextFieldValue: TextFieldValue = TextFieldValue(),
    placeholder: @Composable (() -> Unit)? = null,
    singleLine: Boolean = true,
    maxLines: Int = if (singleLine) 1 else 10,
    isInputValid: (String) -> Boolean = { it.isNotEmpty() },
    keyboardType: KeyboardType = KeyboardType.Text,
    onDone: (String) -> Unit,
    onDismiss: () -> Unit,
    label: @Composable (() -> Unit)? = null,
    extraContent: (@Composable () -> Unit)? = null,
) {
    val (textFieldValue, onTextFieldValueChange) = remember {
        mutableStateOf(initialTextFieldValue)
    }

    val focusRequester = remember {
        FocusRequester()
    }

    LaunchedEffect(Unit) {
        delay(300)
        focusRequester.requestFocus()
    }

    DefaultDialog(
        onDismiss = onDismiss,
        modifier = modifier,
        icon = icon,
        title = title,
        buttons = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(android.R.string.cancel))
            }

            TextButton(
                enabled = isInputValid(textFieldValue.text),
                onClick = {
                    onDismiss()
                    onDone(textFieldValue.text)
                }
            ) {
                Text(text = stringResource(android.R.string.ok))
            }
        }
    ) {
        TextField(
            value = textFieldValue,
            onValueChange = onTextFieldValueChange,
            label = label,
            placeholder = placeholder,
            singleLine = singleLine,
            maxLines = maxLines,
            colors = OutlinedTextFieldDefaults.colors(),
            keyboardOptions = KeyboardOptions(
                imeAction = if (singleLine) ImeAction.Done else ImeAction.None,
                keyboardType = keyboardType
            ),
            keyboardActions = KeyboardActions(
                onDone = {
                    onDone(textFieldValue.text)
                    onDismiss()
                }
            ),
            modifier = Modifier
                .focusRequester(focusRequester)
        )

        extraContent?.invoke()
    }
}

/**
 * Dialog for user interaction
 *
 * @param title Title of prompt
 * @param titleBar Title of prompt. Specifying this will override title
 * @param onDismiss
 * @param onConfirm
 * @param onReset
 * @param onCancel
 * @param content
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionPromptDialog(
    modifier: Modifier = Modifier,
    title: String? = null,
    titleBar: @Composable (RowScope.() -> Unit)? = null,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onReset: (() -> Unit)? = null,
    onCancel: (() -> Unit)? = null,
    isInputValid: Boolean = true,
    content: @Composable ColumnScope.() -> Unit = {}
) = BasicAlertDialog(
    onDismissRequest = { onDismiss() },
    modifier = Modifier.standardDialogModifier(maxWidth = 520.dp),
    properties = StandardDialogProperties,
    content = {
        Column(
            modifier = Modifier
                .background(
                    AppStyle.surfaces.sheetBackground,
                    AppShapes.Large
                )
                .border(AppStyle.hairlineBorder, AppShapes.Large)
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Column(
                modifier = modifier
                    .padding(12.dp)
                    .weight(1f, false)
            ) {
                // title
                if (titleBar != null) {
                    Row {
                        titleBar()
                    }
                } else if (title != null) {
                    Text(
                        text = title,
                        overflow = TextOverflow.Ellipsis,
                        maxLines = 1,
                        style = MaterialTheme.typography.titleLarge,
                    )
                }

                content() // body
            }

            // bottom options
            // always have an ok, but explicit cancel/reset is optional
            Row(
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (onReset != null) {
                    Row(modifier = Modifier.weight(1f)) {
                        TextButton(
                            onClick = { onReset() },
                        ) {
                            Text(stringResource(R.string.reset))
                        }
                    }
                }

                if (onCancel != null) {
                    TextButton(
                        onClick = { onCancel() }
                    ) {
                        Text(stringResource(android.R.string.cancel))
                    }
                }

                TextButton(
                    onClick = { onConfirm() },
                    enabled = isInputValid
                ) {
                    Text(stringResource(android.R.string.ok))
                }
            }
        }
    }
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CounterDialog(
    title: String,
    description: String? = null,
    initialValue: Int,
    upperBound: Int = 100,
    lowerBound: Int = 0,
    unitDisplay: String = "",
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
    onReset: (() -> Unit)? = null,
    onCancel: (() -> Unit)? = null,
) = BasicAlertDialog(
    onDismissRequest = { onDismiss() },
    modifier = Modifier.standardDialogModifier(maxWidth = 460.dp),
    properties = StandardDialogProperties,
    content = {
        val tempValue = rememberSaveable {
            mutableIntStateOf(initialValue)
        }
        Column(
            modifier = Modifier
                .background(
                    MaterialTheme.colorScheme.background,
                    RoundedCornerShape(DialogCornerRadius)
                )
                .fillMaxWidth()
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                // title and description
                Text(
                    text = title,
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 1,
                    style = MaterialTheme.typography.titleLarge,
                )
                if (description != null) {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                // plus minus buttons
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier
                        .padding(horizontal = 8.dp)
                        .fillMaxWidth()
                ) {
                    IconButton(
                        onClick = {
                            if (tempValue.intValue < upperBound) {
                                tempValue.intValue += 1
                            }
                        },
                    ) {
                        Text(
                            text = "+",
//                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleLarge
                        )
                    }


                    IconButton(
                        onClick = {
                            if (tempValue.intValue > lowerBound) {
                                tempValue.intValue -= 1
                            }
                        },
                    ) {
                        Text(
                            text = "—",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                }

                // slider and value display
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "${tempValue.intValue}$unitDisplay",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                    Slider(
                        value = tempValue.intValue.toFloat(),
                        onValueChange = { tempValue.intValue = it.toInt() },
                        valueRange = lowerBound.toFloat()..upperBound.toFloat()
                    )
                }

                // bottom options
                // always have an ok, but explicit cancel/reset is optional
                Row(
                    horizontalArrangement = Arrangement.End,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (onReset != null)
                        Row(modifier = Modifier.weight(1f)) {
                            TextButton(
                                onClick = { onReset() },
                            ) {
                                Text(stringResource(R.string.reset))
                            }
                        }

                    TextButton(
                        onClick = { onConfirm(tempValue.intValue) }
                    ) {
                        Text(stringResource(android.R.string.ok))
                    }

                    if (onCancel != null)
                        TextButton(
                            onClick = { onCancel() }
                        ) {
                            Text(stringResource(android.R.string.cancel))
                        }
                }
            }
        }
    }
)

@Composable
fun DetailsDialog(
    mediaMetadata: MediaMetadata,
    currentFormat: FormatEntity?,
    currentPlayCount: Int?,
    clipboardManager: Clipboard,
    setVisibility: (newState: Boolean) -> Unit,
    isDownloaded: Boolean = false,
    downloadedPath: String? = mediaMetadata.localPath,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = LocalSnackbarHostState.current
    val currentPlaybackDetails = LocalPlayerConnection.current?.currentAudioDetails?.collectAsState()?.value
        ?.takeIf { it.mediaId == mediaMetadata.id }
    val fileAudioDetails = if (mediaMetadata.isLocal || isDownloaded) {
        val downloadUtil = LocalDownloadUtil.current
        val path = if (mediaMetadata.isLocal) mediaMetadata.localPath else downloadedPath
        key(mediaMetadata.id, path, mediaMetadata.isLocal, isDownloaded) {
            produceState<DownloadedAudioDetails?>(null) {
                value = if (mediaMetadata.isLocal) {
                    withContext(Dispatchers.IO) {
                        val uri = path?.let {
                            if (it.startsWith("content://") || it.startsWith("file://")) it.toUri()
                            else File(it).takeIf(File::isAbsolute)?.let(Uri::fromFile)
                        }
                        uri?.let { readDownloadedAudioDetails(context, it) }
                    }
                } else downloadUtil.readAudioDetails(mediaMetadata.id, path)
            }.value
        }
    } else null
    // 文件详情不回退到在线播放缓存或解码后的兼容音频（例如 WMA 转 PCM）。
    val audioDetails = if (mediaMetadata.isLocal || isDownloaded) {
        AudioStreamDetails(
            mimeType = fileAudioDetails?.mimeType,
            codec = fileAudioDetails?.codec,
            bitrate = fileAudioDetails?.bitrate,
            sampleRate = fileAudioDetails?.sampleRate,
            bitsPerSample = fileAudioDetails?.bitsPerSample,
            sizeBytes = fileAudioDetails?.sizeBytes,
        )
    } else currentPlaybackDetails?.details ?: AudioStreamDetails()

    AlertDialog(
        modifier = Modifier.standardDialogModifier(maxWidth = 560.dp),
        properties = StandardDialogProperties,
        shape = AppShapes.Large,
        containerColor = AppStyle.surfaces.sheetBackground,
        tonalElevation = 0.dp,
        onDismissRequest = { setVisibility(false) },
        icon = {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null
            )
        },
        confirmButton = {
            TextButton(
                onClick = { setVisibility(false) }
            ) {
                Text(stringResource(android.R.string.ok))
            }
        },
        text = {
            val scrollState = rememberScrollState()
            Column(
                modifier = Modifier
                    .sizeIn(minWidth = 280.dp, maxWidth = 560.dp)
                    .then(if (scrollState.canScrollForward) Modifier.fadingEdge(bottom = 20.dp) else Modifier)
                    .verticalScroll(scrollState)
                    .padding(bottom = 12.dp)
            ) {
                val trackDetails = mutableListOf(
                    stringResource(R.string.song_title) to mediaMetadata.title,
                    stringResource(R.string.song_artists) to mediaMetadata.artists
                        .filter { it.name.isNotBlank() }.joinToString { it.name }.takeIf { it.isNotEmpty() },
                    stringResource(R.string.media_id) to mediaMetadata.id,
                    stringResource(R.string.play_count) to currentPlayCount?.toString()
                )

                if (mediaMetadata.isLocal) {
                    mediaMetadata.trackNumber?.let {
                        trackDetails.add(stringResource(R.string.track_number) to it.toString())
                    }
                    mediaMetadata.discNumber?.let {
                        trackDetails.add(stringResource(R.string.disc_number) to it.toString())
                    }
                    trackDetails.add(stringResource(R.string.sort_by_date_released) to mediaMetadata.getDateString())
                    trackDetails.add(stringResource(R.string.sort_by_date_modified) to mediaMetadata.getDateModifiedString())
                }

                val fileDetails = mutableListOf(
                    stringResource(R.string.mime_type) to audioDetails.mimeType,
                    stringResource(R.string.codecs) to audioDetails.codec,
                    stringResource(R.string.bitrate) to audioDetails.bitrate?.let { "${it / 1000} Kbps" },
                    stringResource(R.string.sample_rate) to audioDetails.sampleRate?.let { "$it Hz" },
                    stringResource(R.string.bits_per_sample) to audioDetails.bitsPerSample?.let { "$it bit" },
                )

                if (!mediaMetadata.isLocal && !isDownloaded) {
                    fileDetails.add(stringResource(R.string.loudness) to audioDetails.loudnessDb?.let { "$it dB" })
                }

                fileDetails.add(stringResource(R.string.file_size) to audioDetails.sizeBytes?.let { Formatter.formatShortFileSize(context, it) })

                if (mediaMetadata.isLocal) {
                    fileDetails.add(stringResource(R.string.file_path) to mediaMetadata.localPath)
                }

                currentFormat?.takeUnless { isDownloaded }?.extraComment?.let {
                    fileDetails.add(stringResource(R.string.extra_details) to it)
                }

                val detailGroups = listOf(
                    stringResource(R.string.details_track_group) to trackDetails,
                    stringResource(R.string.details_file_group) to fileDetails,
                )

                detailGroups.forEachIndexed { groupIndex, (groupTitle, details) ->
                    if (groupIndex > 0) {
                        Spacer(Modifier.height(16.dp))
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    Text(
                        text = groupTitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )

                    details.forEach { (label, text) ->
                        val displayText = text ?: stringResource(R.string.unknown)
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            text = displayText,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {
                                    val clipData = ClipData.newPlainText(label, AnnotatedString(displayText))
                                    clipboardManager.nativeClipboard.setPrimaryClip(clipData)

                                    coroutineScope.launch {
                                        val job = launch {
                                            snackbarHostState.showSnackbar(
                                                message = context.getString(R.string.copied),
                                                withDismissAction = true,
                                                duration = SnackbarDuration.Indefinite
                                            )
                                        }
                                        delay(SNACKBAR_VERY_SHORT)
                                        job.cancel()
                                    }
                                }
                            )
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }
    )
}

@Composable
fun InfoLabel(
    text: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
) = Row(
    verticalAlignment = Alignment.CenterVertically,
    modifier = modifier.padding(horizontal = 8.dp)
) {
    Icon(
        if (isError) Icons.Outlined.Error else Icons.Outlined.Info,
        contentDescription = null,
        tint = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
        modifier = Modifier.padding(4.dp)
    )
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}
