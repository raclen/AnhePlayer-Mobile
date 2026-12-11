package com.dd3boh.outertune.ui.screens.online

/**
 * QQ 音乐登录页签。QQ / 微信扫码使用本地原生二维码，直接请求官方登录二维码接口；
 * 网页登录保留为上游改版或授权异常时的兜底入口。
 */
internal enum class QqLoginMethod(
    val label: String,
    val hint: String,
) {
    QQ_QR(
        label = "QQ 扫码",
        hint = "请用 QQ「扫一扫」扫描二维码；也可截图后尝试从相册识别。确认扫码后，请继续完成下方 QQ 官方授权。识别受限时可用另一台手机扫描或改用「网页登录」。",
    ),
    WECHAT_QR(
        label = "微信扫码",
        hint = "用微信扫一扫；也可以截图后到微信「扫一扫 → 相册」中识别。",
    ),
    WEB(
        label = "网页登录",
        hint = "请在 QQ 音乐官方网页点击「登录」，完成授权后会自动验证。",
    ),
}
