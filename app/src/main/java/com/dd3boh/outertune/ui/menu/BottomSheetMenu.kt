/*
 * Copyright (C) 2024 z-huang/InnerTune
 * Copyright (C) 2025 OuterTune Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.ui.menu

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.ui.dialog.MusicTagEditorHost
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle


@Stable
class MenuState @OptIn(ExperimentalMaterial3Api::class) constructor(
    val sheetState: SheetState,
    isVisible: Boolean = false,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    var isVisible by mutableStateOf(isVisible)
    var content by mutableStateOf(content)
    var isPlayerMenu by mutableStateOf(false)
        private set
    var isDismissing by mutableStateOf(false)
        private set
    var presentationId by mutableIntStateOf(0)
        private set
    var tagEditorTarget by mutableStateOf<MediaMetadata?>(null)
        private set

    fun openTagEditor(metadata: MediaMetadata) {
        // 音乐标签编辑仅适用于本地音乐，非本地来源直接忽略。
        if (!metadata.isLocal || metadata.localPath.isNullOrBlank()) return
        tagEditorTarget = metadata
        dismiss()
    }

    fun closeTagEditor() {
        tagEditorTarget = null
    }

    @OptIn(ExperimentalMaterial3Api::class)
    fun show(playerMenu: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
        presentationId++
        this.content = content
        isPlayerMenu = playerMenu
        isDismissing = false
        isVisible = true
    }

    @OptIn(ExperimentalMaterial3Api::class)
    fun dismiss() {
        if (isPlayerMenu) {
            isDismissing = true
        } else {
            finishDismiss()
        }
    }

    internal fun finishDismiss(presentationId: Int = this.presentationId) {
        if (presentationId != this.presentationId) return
        isVisible = false
        isDismissing = false
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BottomSheetMenu(
    modifier: Modifier = Modifier,
    state: MenuState,
    background: Color = Color.Transparent,
) {
    val focusManager = LocalFocusManager.current

    state.tagEditorTarget?.takeIf { it.isLocal && !it.localPath.isNullOrBlank() }?.let { target ->
        MusicTagEditorHost(
            mediaMetadata = target,
            onDismiss = state::closeTagEditor,
        )
    }

    if (state.isVisible) {
        val density = LocalDensity.current
        val containerSize = LocalWindowInfo.current.containerSize
        val windowWidth = with(density) { containerSize.width.toDp() }
        val windowHeight = with(density) { containerSize.height.toDp() }
        val isWideLandscape = windowWidth >= 600.dp && windowWidth > windowHeight
        val topInset = with(density) { WindowInsets.safeDrawing.getTop(this).toDp() }
        // 矮屏车机横屏下适当收紧顶部留白，保留更多操作区可视高度。
        val topGap = if (isWideLandscape && windowHeight < 600.dp) 8.dp else 24.dp
        val maxHeight = (windowHeight - topInset - topGap).coerceAtLeast(0.dp)
        val sheetBg = if (background != Color.Transparent) background else AppStyle.surfaces.sheetBackground

        if (state.isPlayerMenu) {
            // 所有对象操作菜单一次滑到限定高度，统一展开、拖柄和收起动画。
            val playerSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            val presentationId = state.presentationId
            val playerSheetMaxWidth = if (isWideLandscape) 680.dp else 560.dp

            LaunchedEffect(state.isDismissing, presentationId) {
                if (state.isDismissing) {
                    playerSheetState.hide()
                    focusManager.clearFocus()
                    state.finishDismiss(presentationId)
                }
            }

            ModalBottomSheet(
                onDismissRequest = {
                    focusManager.clearFocus()
                    state.finishDismiss(presentationId)
                },
                sheetState = playerSheetState,
                sheetMaxWidth = playerSheetMaxWidth,
                shape = AppShapes.BottomSheetTop,
                containerColor = sheetBg,
                tonalElevation = 0.dp,
                dragHandle = {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(28.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 40.dp, height = 4.dp)
                                .background(
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                    RoundedCornerShape(50),
                                ),
                        )
                    }
                },
                // 顶部安全区已由 maxHeight 留在面板外，内容只避让底部和两侧。
                contentWindowInsets = {
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                },
                modifier = modifier
                    .widthIn(max = playerSheetMaxWidth)
                    .heightIn(max = maxHeight)
                    .fillMaxHeight(),
            ) {
                state.content(this)
            }
            return
        }

        // 所有非播放器菜单共享同一套 Salt 风格圆角、拖柄、底色与宽屏限宽容器。
        ModalBottomSheet(
            onDismissRequest = {
                focusManager.clearFocus()
                state.isVisible = false
            },
            sheetState = state.sheetState,
            sheetMaxWidth = 560.dp,
            shape = AppShapes.BottomSheetTop,
            containerColor = sheetBg,
            tonalElevation = 0.dp,
            dragHandle = { BottomSheetDefaults.DragHandle(width = 40.dp, height = 4.dp) },
            contentWindowInsets = { WindowInsets.safeDrawing },
            modifier = modifier
                .widthIn(max = 560.dp)
                .heightIn(max = maxHeight),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                state.content(this)
            }
        }
    }
}
