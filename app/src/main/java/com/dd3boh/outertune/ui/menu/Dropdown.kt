/*
 * Copyright (C) 2025 O﻿ute﻿rTu﻿ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */
package com.dd3boh.outertune.ui.menu

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.LocalMenuState
import com.dd3boh.outertune.R

data class DropdownItem(
    val title: String,
    val leadingIcon: @Composable (() -> Unit)?,
    val action: () -> Unit,
    val secondaryDropdown: List<DropdownItem>? = null
)

@Composable
fun ActionDropdown(
    actions: List<DropdownItem>,
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit = {},
    extraContent: @Composable (() -> Unit)? = null,
) {
    val menuState = LocalMenuState.current
    val currentActions by rememberUpdatedState(actions)
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clickable(
                onClick = {
                    menuState.show {
                        ActionDropdownMenu(
                            actions = currentActions,
                            onAction = {
                                menuState.dismiss()
                                currentOnDismiss()
                            },
                            onDismiss = menuState::dismiss,
                        )
                    }
                }
            )
    ) {
        if (extraContent == null) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = stringResource(R.string.more_options),
                modifier = modifier
                    .padding(4.dp),
            )
        } else {
            extraContent()
        }
    }
}

/** 页面操作沿用原有筛选、导入等功能，但不再弹出多层悬浮小菜单。 */
@Composable
private fun ActionDropdownMenu(
    actions: List<DropdownItem>,
    onAction: () -> Unit,
    onDismiss: () -> Unit,
) {
    var path by remember { mutableStateOf(emptyList<DropdownItem>()) }
    val visibleActions = path.lastOrNull()?.secondaryDropdown ?: actions
    val configuration = LocalConfiguration.current
    val isWideLandscape = configuration.screenWidthDp >= 600 &&
        configuration.screenWidthDp > configuration.screenHeightDp
    val entries = visibleActions.map<DropdownItem, @Composable (Modifier) -> Unit> { item ->
        { modifier ->
            PlayerMenuAction(
                title = item.title,
                modifier = modifier,
                compact = isWideLandscape,
                icon = { item.leadingIcon?.invoke() },
                trailingContent = {
                    if (item.secondaryDropdown != null) {
                        Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
            ) {
                if (item.secondaryDropdown != null) {
                    path = path + item
                } else {
                    item.action()
                    onAction()
                }
            }
        }
    }
    // 进入或返回子菜单时从顶部展示，不继承上一层的浏览位置。
    key(path) {
        ActionMenuLayout(
            title = path.lastOrNull()?.title ?: stringResource(R.string.more_options),
            isWideLandscape = isWideLandscape,
            actionEntries = entries,
            onDismiss = onDismiss,
            onBack = if (path.isEmpty()) null else { { path = path.dropLast(1) } },
        )
    }
}
