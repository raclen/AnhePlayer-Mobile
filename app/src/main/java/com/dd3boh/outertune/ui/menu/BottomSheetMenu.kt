/*
 * Copyright (C) 2024 z-huang/InnerTune
 * Copyright (C) 2025 OuterTune Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.ui.menu

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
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

    @OptIn(ExperimentalMaterial3Api::class)
    fun show(playerMenu: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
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

    if (state.isVisible) {
        val density = LocalDensity.current
        val windowHeight = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
        val topInset = with(density) { WindowInsets.safeDrawing.getTop(this).toDp() }
        val maxHeight = (windowHeight - topInset - 24.dp).coerceAtLeast(0.dp)
        val sheetBg = if (background != Color.Transparent) background else AppStyle.surfaces.sheetBackground

        if (state.isPlayerMenu) {
            // 播放器菜单一次滑到限定高度，不停在半展开状态，也不能拖成全屏。
            val playerSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            val presentationId = state.presentationId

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
                shape = AppShapes.BottomSheetTop,
                containerColor = sheetBg,
                dragHandle = { BottomSheetDefaults.DragHandle(width = 40.dp, height = 4.dp) },
                contentWindowInsets = { WindowInsets.safeDrawing },
                modifier = modifier
                    .widthIn(max = 560.dp)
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
            shape = AppShapes.BottomSheetTop,
            containerColor = sheetBg,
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
