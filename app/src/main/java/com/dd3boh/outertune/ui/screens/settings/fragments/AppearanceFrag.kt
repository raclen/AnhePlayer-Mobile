/*
 * Copyright (C) 2025 O‌ute‌rTu‌ne Project
 *
 * SPDX-License-Identifier: GPL-3.0
 *
 * For any other attributions, refer to the git commit history
 */

package com.dd3boh.outertune.ui.screens.settings.fragments

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.SlimNavBarKey
import com.dd3boh.outertune.constants.UiScaleMode
import com.dd3boh.outertune.constants.UiScaleModeKey
import com.dd3boh.outertune.ui.component.SwitchPreference
import com.dd3boh.outertune.ui.screens.settings.SettingsListPreference
import com.dd3boh.outertune.ui.utils.label
import com.dd3boh.outertune.utils.rememberEnumPreference
import com.dd3boh.outertune.utils.rememberPreference

@Composable
fun ColumnScope.AppearanceMiscFrag() {
    val (slimNav, onSlimNavChange) = rememberPreference(SlimNavBarKey, defaultValue = false)
    val (uiScaleMode, onUiScaleModeChange) = rememberEnumPreference(UiScaleModeKey, defaultValue = UiScaleMode.AUTO)

    SettingsListPreference(
        title = { Text("界面显示缩放") },
        icon = { Icon(Icons.Rounded.AspectRatio, null) },
        selectedValue = uiScaleMode,
        values = UiScaleMode.entries,
        onValueSelected = onUiScaleModeChange,
        valueText = { it.label() },
    )

    SwitchPreference(
        title = { Text(stringResource(R.string.slim_navbar_title)) },
        description = stringResource(R.string.slim_navbar_description),
        icon = { Icon(Icons.Rounded.MoreHoriz, null) },
        checked = slimNav,
        onCheckedChange = onSlimNavChange
    )
}
