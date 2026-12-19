package com.dd3boh.outertune.source.subsonic

import java.net.URI

/** 队列、数据库和 Coil 使用不带服务器地址或认证参数的封面引用。 */
internal data class SubsonicArtwork(val serverId: String, val coverId: String) {
    companion object {
        private const val SCHEME = "subsonic-cover"
        private val serverIdPattern = Regex("[A-Za-z0-9_-]{1,100}")
        private val coverIdPattern = Regex("[A-Za-z0-9_./:+@=-]{1,512}")

        private fun isCoverId(value: String): Boolean = coverIdPattern.matches(value) && !value.contains("://")

        fun reference(serverId: String, coverId: String?): String? {
            if (!serverIdPattern.matches(serverId) || coverId == null || !isCoverId(coverId)) return null
            return URI(SCHEME, null, "/$serverId/$coverId", null).toASCIIString()
        }

        fun parse(reference: String): SubsonicArtwork? {
            if (!reference.startsWith("$SCHEME:")) return null
            val uri = runCatching { URI(reference) }.getOrNull() ?: return null
            if (uri.rawAuthority != null || uri.rawQuery != null || uri.rawFragment != null) return null
            val parts = uri.path?.removePrefix("/")?.split('/', limit = 2) ?: return null
            if (parts.size != 2 || !serverIdPattern.matches(parts[0]) || !isCoverId(parts[1])) return null
            return SubsonicArtwork(parts[0], parts[1])
        }
    }
}
