package com.dd3boh.outertune.ui.screens.online

/**
 * QQ 音乐登录页签。三个页签都从官方个人中心发起，区别只在于是否点击官方登录弹窗里
 * 已经展示的 QQ / 微信选项；二维码、state 和回调全部由 y.qq.com 自己生成。
 */
internal enum class QqLoginMethod(
    val label: String,
    val hint: String,
    private val officialTab: String? = null,
    private val officialFrame: String? = null,
) {
    QQ_QR(
        label = "QQ 扫码",
        hint = "请用手机 QQ 扫码。若官方页面显示「快捷登录」，点「扫码登录」切换。",
        officialTab = "QQ登录",
        officialFrame = ".login-box-bd__qq iframe",
    ),
    WECHAT_QR(
        label = "微信扫码",
        hint = "请使用微信扫一扫扫描官方页面的二维码。",
        officialTab = "微信登录",
        officialFrame = "iframe.login-box-bd__ifr_wx",
    ),
    WEB(
        label = "网页登录",
        hint = "请在 QQ 音乐官方网页点击「登录」，完成授权后会自动验证。",
    );

    /**
     * 只点击个人中心和官方登录框已展示的选项。二维码、会话和回调均由官方页面管理。
     * 不支持自动切换的 WebView 或上游改版时，仍可在原网页手动选择。
     */
    val entryAction: MusicWebEntryAction? by lazy {
        if (officialTab == null || officialFrame == null) null
        else MusicWebEntryAction(
            script = """
        (function() {
          if (location.origin !== 'https://y.qq.com' ||
              !['/n/ryqq_v2/profile', '/n/ryqq_v2/profile/'].includes(location.pathname)) return false;
          function visible(node) {
            if (!node || !node.getClientRects().length) return false;
            var style = getComputedStyle(node);
            return style.display !== 'none' && style.visibility === 'visible';
          }
          var box = Array.from(document.querySelectorAll('.login-box')).find(visible);
          if (!box) {
            var login = Array.from(document.querySelectorAll('a.profile_unlogin__btn, a.top_login__link')).find(function(link) {
              return visible(link) && ['立即登录', '登录'].includes(link.textContent.trim());
            });
            if (login) login.click();
            return false;
          }
          var target = Array.from(box.querySelectorAll('a.login-box-tit__item')).find(function(tab) {
            return visible(tab) && tab.textContent.trim() === '$officialTab';
          });
          if (!target) return false;
          if (!target.classList.contains('current')) {
            target.click();
            return false;
          }
          return visible(box.querySelector('$officialFrame'));
        })()
            """.trimIndent(),
            fallbackHint = "未能自动打开${label}。请在官方页面点击「登录」，选择「$officialTab」继续。",
            frameAction = if (this == QQ_QR) qqScanFrameAction else null,
        )
    }
}

private const val QQ_CONNECT_ORIGIN = "https://graph.qq.com"

private val qqScanFrameAction = MusicWebFrameAction(
    origin = QQ_CONNECT_ORIGIN,
    script = """
        (function() {
          if (window === window.top || location.origin !== '$QQ_CONNECT_ORIGIN' ||
              !['/connect', '/connect/'].includes(location.pathname) ||
              !document.referrer.startsWith('https://y.qq.com/')) return;
          function visible(node) {
            return node.getClientRects().length > 0 && getComputedStyle(node).visibility === 'visible';
          }
          var attempts = 0;
          var timer = setInterval(function() {
            if (++attempts >= 32) clearInterval(timer);
            if (Array.from(document.querySelectorAll('.scan-login-panel__title')).some(visible)) {
              clearInterval(timer);
              return;
            }
            var scan = Array.from(document.querySelectorAll('button.login-mode-switcher__item')).find(function(button) {
              return button.textContent.trim() === '扫码登录' && !button.disabled && visible(button);
            });
            if (scan) {
              clearInterval(timer);
              scan.click();
            }
          }, 250);
        })();
    """.trimIndent(),
)
