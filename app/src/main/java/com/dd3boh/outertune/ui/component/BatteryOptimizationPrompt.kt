package com.dd3boh.outertune.ui.component

import android.os.Build
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import com.dd3boh.outertune.constants.BatteryOptimizationPromptedKey
import com.dd3boh.outertune.ui.dialog.StandardDialogProperties
import com.dd3boh.outertune.ui.dialog.standardDialogModifier
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.utils.BatteryOptimizationHelper
import com.dd3boh.outertune.utils.dataStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * 首次进入稳定首页且尚未允许后台运行时，一次性引导用户开启电池优化无限制，
 * 避免锁屏或切后台时被系统省电策略中断播放或切断网络。
 */
@Composable
fun BatteryOptimizationPrompt(canShow: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return

    val context = LocalContext.current
    var showDialog by remember { mutableStateOf(false) }

    LaunchedEffect(canShow) {
        if (!canShow || showDialog) return@LaunchedEffect
        // 晚于更新弹窗再检查，避免与启动扫描、更新提醒或权限申请重叠。
        delay(1_500)
        if (BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context)) return@LaunchedEffect
        val alreadyPrompted = context.dataStore.data.first()[BatteryOptimizationPromptedKey] == true
        if (alreadyPrompted) return@LaunchedEffect
        // 展示前先落盘，避免用户点空白关闭或切走后每次启动反复打扰。
        context.dataStore.edit { prefs -> prefs[BatteryOptimizationPromptedKey] = true }
        showDialog = true
    }

    if (!showDialog) return

    AlertDialog(
        modifier = Modifier.standardDialogModifier(),
        properties = StandardDialogProperties,
        shape = AppShapes.Large,
        containerColor = AppStyle.surfaces.sheetBackground,
        tonalElevation = 0.dp,
        onDismissRequest = { showDialog = false },
        title = { Text("允许后台持续运行") },
        text = {
            Text("为了避免息屏或切后台时播放中断、断流，建议允许应用在后台持续运行。华为等设备如仍被系统限制，可在应用详情的耗电管理中设为手动管理。")
        },
        confirmButton = {
            TextButton(onClick = {
                showDialog = false
                BatteryOptimizationHelper.requestIgnoreBatteryOptimization(context)
            }) {
                Text("去允许")
            }
        },
        dismissButton = {
            TextButton(onClick = { showDialog = false }) {
                Text("稍后再说")
            }
        },
    )
}
