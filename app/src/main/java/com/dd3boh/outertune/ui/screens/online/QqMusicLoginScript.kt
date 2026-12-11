package com.dd3boh.outertune.ui.screens.online

import com.dd3boh.outertune.source.qq.QqWebLoginProtocol

// 只发送固定可见性状态，不读取二维码图像、Cookie 或表单。定期续约避免子 frame 无声销毁后仍可截图。
private val qrVisibilityObserver = """
    function observeQrVisibility(isVisible) {
      var bridge = window.${MUSIC_WEB_QR_STATE_CHANNEL};
      if (!bridge || typeof bridge.postMessage !== 'function') return;
      var last = null;
      function update(force) {
        var next = document.visibilityState === 'visible' && isVisible();
        if (next !== last || (next && force)) bridge.postMessage(next ? 'qr-visible' : 'qr-hidden');
        last = next;
      }
      function protect() {
        if (last !== false) bridge.postMessage('qr-hidden');
        last = false;
      }
      document.addEventListener('visibilitychange', function() { update(false); });
      window.addEventListener('pagehide', protect);
      window.addEventListener('pageshow', function() { update(false); });
      function observe() {
        new MutationObserver(function() { update(false); }).observe(document.documentElement, {
          childList: true, subtree: true, attributes: true, attributeFilter: ['class', 'style', 'hidden', 'src'],
        });
        update(false);
      }
      if (document.documentElement) observe();
      else document.addEventListener('DOMContentLoaded', observe, {once: true});
      setInterval(function() { update(true); }, 500);
    }
""".trimIndent()

internal enum class QqLoginMethod(
    val label: String,
    val hint: String,
) {
    QQ_QR(
        label = "QQ 扫码",
        hint = "请用 QQ 扫描官方二维码。若未自动出码，请选择网页里的「扫码登录」。支持截图时可从 QQ 相册识别；扫码后请按官方提示完成授权。",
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

// 只选中官方页面已经显示的入口；不生成二维码、不读取授权数据，也不点击「同意授权」。
internal val qqScanWebEntry = MusicWebEntryAction(
    script = """
        (function() {
          if (location.origin !== '${QqWebLoginProtocol.MUSIC_ORIGIN}' ||
              !['/n/ryqq_v2/profile', '/n/ryqq_v2/profile/'].includes(location.pathname)) return false;
          function visible(node) {
            return node && node.getClientRects().length > 0 && getComputedStyle(node).visibility === 'visible';
          }
          var box = Array.from(document.querySelectorAll('.login-box')).find(visible);
          if (!box) {
            var link = Array.from(document.querySelectorAll('a.profile_unlogin__btn, a.top_login__link')).find(function(node) {
              return visible(node) && ['立即登录', '登录'].includes(node.textContent.trim());
            });
            if (link) link.click();
            return false;
          }
          var tab = Array.from(box.querySelectorAll('.login-box-tit__item')).find(function(node) {
            return visible(node) && node.textContent.trim() === 'QQ登录';
          });
          if (!tab) return false;
          if (!tab.classList.contains('current')) {
            tab.click();
            return false;
          }
          return visible(box.querySelector('.login-box-bd__qq iframe')) === true;
        })()
    """.trimIndent(),
    fallbackHint = "如果没有自动出码，请在官方网页选择「登录 → QQ 登录 → 扫码登录」。",
    captureContainerScript = """
        (function() {
          if (window !== window.top || location.origin !== '${QqWebLoginProtocol.MUSIC_ORIGIN}' ||
              !['/n/ryqq_v2/profile', '/n/ryqq_v2/profile/'].includes(location.pathname)) return;
          function visible(node) {
            return node && node.getClientRects().length > 0 && getComputedStyle(node).visibility === 'visible';
          }
          function isQrContainerVisible() {
            return Array.from(document.querySelectorAll('.login-box .login-box-bd__qq iframe')).some(function(frame) {
              try {
                var url = new URL(frame.src);
                return visible(frame.closest('.login-box')) && visible(frame) &&
                  url.origin === '${QqWebLoginProtocol.CONNECT_ORIGIN}' && ['/connect', '/connect/'].includes(url.pathname);
              } catch (_) { return false; }
            });
          }
          $qrVisibilityObserver
          observeQrVisibility(isQrContainerVisible);
        })();
    """.trimIndent(),
    frameAction = MusicWebFrameAction(
        origin = QqWebLoginProtocol.CONNECT_ORIGIN,
        script = """
            (function() {
              if (window === window.top || location.origin !== '${QqWebLoginProtocol.CONNECT_ORIGIN}' ||
                  !['/connect', '/connect/'].includes(location.pathname)) return;
              try {
                if (new URL(document.referrer).origin !== '${QqWebLoginProtocol.MUSIC_ORIGIN}') return;
              } catch (_) { return; }
              function visible(node) {
                return node && node.getClientRects().length > 0 && getComputedStyle(node).visibility === 'visible';
              }
              function anyVisible(selector) { return Array.from(document.querySelectorAll(selector)).some(visible); }
              var attempts = 0;
              var timer = setInterval(function() {
                if (++attempts >= 32 || anyVisible('.scan-login-panel__title')) {
                  clearInterval(timer);
                  return;
                }
                var scan = Array.from(document.querySelectorAll('button.login-mode-switcher__item')).find(function(node) {
                  return visible(node) && !node.disabled && node.textContent.trim() === '扫码登录';
                });
                if (scan) {
                  clearInterval(timer);
                  scan.click();
                }
              }, 250);
              function isQrVisible() {
                return anyVisible('.scan-login-panel__qrcode .plain-qrcode[role="img"]') &&
                  !anyVisible('.scan-login-panel__loading-mask, .scan-login-panel__error-mask, .scan-login-panel__status, [role="dialog"], input');
              }
              $qrVisibilityObserver
              observeQrVisibility(isQrVisible);
            })();
        """.trimIndent(),
    ),
)
