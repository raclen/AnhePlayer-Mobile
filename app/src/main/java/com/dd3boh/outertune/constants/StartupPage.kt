package com.dd3boh.outertune.constants

import androidx.datastore.preferences.core.Preferences

internal enum class StartupPage(
    val route: String,
    val label: String,
    private val visibilityKey: Preferences.Key<Boolean>? = null,
) {
    LOCAL_MUSIC("songs", "本地音乐"),
    PLAYLISTS("playlists", "歌单"),
    TOPLIST("toplist", "排行榜"),
    HOT_PLAYLISTS("recommend-sheets", "热门歌单"),
    NETEASE("netease-recommend", "网易云推荐", ShowNeteaseRecommendKey),
    KUGOU("kugou", "酷狗专区", ShowKugouKey),
    RADIO("radio", "电台", ShowRadioKey);

    companion object {
        fun available(settings: Preferences) = entries.filter { page ->
            page.visibilityKey?.let { settings[it] } != false
        }

        fun selected(settings: Preferences) =
            available(settings).firstOrNull { it.route == settings[StartupPageKey] } ?: LOCAL_MUSIC
    }
}
