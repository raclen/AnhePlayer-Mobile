package com.dd3boh.outertune.updates

/** 仅允许经项目代码写死的 HTTPS 镜像前缀转发官方 GitHub 发布地址，避免读取不可信外部地址。 */
internal val RELEASE_DOWNLOAD_MIRRORS = listOf(
    "https://ghfast.top/",
    "https://cdn.gh-proxy.org/",
    "https://gh-proxy.org/",
    "https://hk.gh-proxy.org/",
    "",
)

internal val RELEASE_API_MIRRORS = listOf(
    "https://cdn.gh-proxy.org/",
    "https://gh-proxy.org/",
    "https://hk.gh-proxy.org/",
    "",
)

internal fun buildMirroredUrl(mirrorPrefix: String, canonicalUrl: String): String {
    require(canonicalUrl.startsWith("https://")) { "仅支持 HTTPS 官方地址" }
    if (mirrorPrefix.isEmpty()) return canonicalUrl
    require(mirrorPrefix.startsWith("https://") && mirrorPrefix.endsWith("/")) { "镜像前缀格式无效" }
    return "$mirrorPrefix$canonicalUrl"
}
