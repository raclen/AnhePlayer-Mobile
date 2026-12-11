package com.dd3boh.outertune.constants

import androidx.datastore.preferences.core.Preferences

internal enum class StartupPage(
    val route: String,
    val label: String,
    val visibilityKey: Preferences.Key<Boolean>? = null,
    val visibleByDefault: Boolean = true,
    val availableInApp: Boolean = true,
) {
    LOCAL_MUSIC("songs", "本地音乐"),
    PLAYLISTS("playlists", "歌单"),
    TOPLIST("toplist", "排行榜"),
    HOT_PLAYLISTS("recommend-sheets", "热门歌单"),
    NETEASE("netease-recommend", "网易云推荐", ShowNeteaseRecommendKey),
    KUGOU("kugou", "酷狗专区", ShowKugouKey),
    QQ("qq-music", "QQ 音乐", ShowQqZoneKey, visibleByDefault = false),
    // 保留旧偏好和路由用于升级兼容；在账号接入之前不能显示专区。
    QISHUI("qishui", "汽水音乐", ShowQishuiZoneKey, visibleByDefault = false, availableInApp = false),
    RADIO("radio", "电台", ShowRadioKey);

    fun isVisible(enabled: Boolean) = availableInApp && enabled

    companion object {
        fun available(settings: Preferences) = entries.filter { page ->
            page.isVisible(page.visibilityKey?.let { settings[it] } ?: page.visibleByDefault)
        }

        fun selected(settings: Preferences) =
            available(settings).firstOrNull { it.route == settings[StartupPageKey] } ?: LOCAL_MUSIC
    }
}
