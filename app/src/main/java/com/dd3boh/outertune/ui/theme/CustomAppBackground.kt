package com.dd3boh.outertune.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import com.dd3boh.outertune.constants.DEFAULT_CUSTOM_BACKGROUND_OPACITY
import com.dd3boh.outertune.constants.PlayerBackgroundStyle
import com.dd3boh.outertune.constants.PlayerBackgroundStyleKey
import com.dd3boh.outertune.constants.PlayerCustomBackgroundOpacityKey
import com.dd3boh.outertune.constants.PlayerCustomBackgroundPathKey
import com.dd3boh.outertune.utils.rememberEnumPreference
import com.dd3boh.outertune.utils.rememberPreference
import java.io.File

/**
 * 主导航内容的背景层。必须放在 NavHost 之前，避免页面自身的根容器把图片完全遮住。
 * 自定义背景只在用户选择 CUSTOM_IMAGE 且文件仍然存在时显示，其他背景样式保持原行为。
 */
@Composable
fun CustomAppBackground(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val playerBackground by rememberEnumPreference(
        PlayerBackgroundStyleKey,
        defaultValue = PlayerBackgroundStyle.FOLLOW_THEME,
    )
    val backgroundPath by rememberPreference(PlayerCustomBackgroundPathKey, defaultValue = "")
    val backgroundOpacity by rememberPreference(
        PlayerCustomBackgroundOpacityKey,
        defaultValue = DEFAULT_CUSTOM_BACKGROUND_OPACITY,
    )
    val backgroundFile = remember(playerBackground, backgroundPath) {
        if (playerBackground == PlayerBackgroundStyle.CUSTOM_IMAGE && backgroundPath.isNotBlank()) {
            File(context.filesDir, backgroundPath).takeIf { it.isFile && it.length() > 0 }
        } else {
            null
        }
    }
    val isDark = isSystemInDarkTheme()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        if (backgroundFile != null) {
            AsyncImage(
                model = backgroundFile,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(backgroundOpacity.coerceIn(0.2f, 0.8f)),
            )
            // 页面文字密度高于播放器，增加一层轻微主题色遮罩，保证列表和设置可读。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        if (isDark) Color.Black.copy(alpha = 0.28f)
                        else Color.White.copy(alpha = 0.48f)
                    ),
            )
        }
    }
}
