/*
 * Copyright (C) 2025 O⁠ute⁠rTu⁠ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.ui.dialog

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.R
import com.dd3boh.outertune.db.entities.PlaylistEntity
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.theme.SaltGroupedCard
import com.dd3boh.outertune.ui.theme.SaltPrimaryActionButton
import com.dd3boh.outertune.ui.theme.SaltSecondaryActionButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDateTime

@Composable
fun CreatePlaylistDialog(
    onDismiss: () -> Unit,
    initialTextFieldValue: String? = null,
) {
    val database = LocalDatabase.current
    val coroutineScope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }

    val initialText = initialTextFieldValue.orEmpty()
    var textFieldValue by remember {
        mutableStateOf(
            TextFieldValue(
                text = initialText,
                selection = TextRange(initialText.length),
            )
        )
    }

    LaunchedEffect(Unit) {
        delay(250)
        focusRequester.requestFocus()
    }

    fun submit() {
        val playlistName = textFieldValue.text.trim()
        if (playlistName.isEmpty()) return
        onDismiss()
        coroutineScope.launch(Dispatchers.IO) {
            database.query {
                insert(
                    PlaylistEntity(
                        name = playlistName,
                        browseId = null,
                        bookmarkedAt = LocalDateTime.now(),
                        isEditable = true,
                        isLocal = true,
                    )
                )
            }
        }
    }

    SaltDialogShell(
        onDismiss = onDismiss,
        header = {
            SaltDialogHeader(
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                title = stringResource(R.string.create_playlist),
                subtitle = "创建本地歌单，收藏喜欢的音乐",
            )
        },
        buttons = {
            SaltSecondaryActionButton(
                onClick = onDismiss,
                contentPadding = PaddingValues(horizontal = 16.dp),
            ) {
                Text(stringResource(android.R.string.cancel))
            }
            SaltPrimaryActionButton(
                onClick = ::submit,
                enabled = textFieldValue.text.isNotBlank(),
                contentPadding = PaddingValues(horizontal = 18.dp),
            ) {
                Text("创建")
            }
        },
    ) {
        SaltGroupedCard {
            Column(modifier = Modifier.padding(14.dp)) {
                SaltDialogFieldLabel(text = stringResource(R.string.import_playlist_name_label))
                Spacer(Modifier.height(8.dp))
                SaltFilledInputField(
                    value = textFieldValue,
                    onValueChange = { textFieldValue = it },
                    placeholder = "输入歌单名称",
                    singleLine = true,
                    textFieldModifier = Modifier.focusRequester(focusRequester),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    trailingContent = if (textFieldValue.text.isNotEmpty()) {
                        {
                            SaltInputClearButton(
                                onClick = { textFieldValue = TextFieldValue("") },
                            )
                        }
                    } else null,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "创建后可随时编辑名称或添加歌曲",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppStyle.surfaces.subText,
                )
            }
        }
    }
}
