package com.dd3boh.outertune.ui.screens.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.dd3boh.outertune.R
import com.dd3boh.outertune.constants.StartupPage
import com.dd3boh.outertune.constants.TopBarInsets
import com.dd3boh.outertune.ui.component.PreferenceGroupTitle
import com.dd3boh.outertune.ui.component.SwitchPreference
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.screens.Screens
import com.dd3boh.outertune.ui.theme.SaltGroupedCard
import com.dd3boh.outertune.ui.utils.backToMain
import com.dd3boh.outertune.utils.rememberPreference

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExtensionsSettingsScreen(navController: NavController, scrollBehavior: TopAppBarScrollBehavior) {
    SettingsContentPane(columnModifier = Modifier.verticalScroll(rememberScrollState())) {
        PreferenceGroupTitle(title = stringResource(R.string.account))
        SaltGroupedCard(modifier = Modifier.fillMaxWidth()) {
            SettingsNavPreference(
                title = { Text(stringResource(R.string.kugou_account)) },
                description = stringResource(R.string.kugou_account_summary),
                icon = { Icon(Icons.Rounded.MusicNote, contentDescription = null) },
                onClick = { navController.navigate("settings/kugou") },
            )
        }
        Spacer(modifier = Modifier.height(16.dp))

        PreferenceGroupTitle(title = stringResource(R.string.extension_visibility_group))
        SaltGroupedCard(modifier = Modifier.fillMaxWidth()) {
            ExtensionVisibilityPreference(StartupPage.NETEASE, Screens.NeteaseRecommend, R.string.extension_netease_summary)
            ExtensionVisibilityPreference(StartupPage.KUGOU, Screens.Kugou, R.string.extension_kugou_summary)
            ExtensionVisibilityPreference(StartupPage.QQ, Screens.QqMusic, R.string.extension_qq_summary)
            ExtensionVisibilityPreference(StartupPage.QISHUI, Screens.Qishui, R.string.extension_qishui_summary)
            ExtensionVisibilityPreference(StartupPage.RADIO, Screens.Radio, R.string.extension_radio_summary)
        }
        Text(
            text = stringResource(R.string.extension_visibility_hint),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(modifier = Modifier.height(96.dp))
    }

    TopAppBar(
        title = { Text(stringResource(R.string.extension_settings)) },
        navigationIcon = {
            IconButton(onClick = navController::navigateUp, onLongClick = navController::backToMain) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
            }
        },
        windowInsets = TopBarInsets,
        scrollBehavior = scrollBehavior,
    )
}

@Composable
private fun ExtensionVisibilityPreference(page: StartupPage, screen: Screens, @StringRes summary: Int) {
    if (!page.availableInApp) return
    val (visible, setVisible) = rememberPreference(requireNotNull(page.visibilityKey), page.visibleByDefault)
    SwitchPreference(
        title = { Text(stringResource(screen.titleId)) },
        description = stringResource(summary),
        icon = { Icon(screen.icon, contentDescription = null) },
        checked = visible,
        onCheckedChange = setVisible,
    )
}
