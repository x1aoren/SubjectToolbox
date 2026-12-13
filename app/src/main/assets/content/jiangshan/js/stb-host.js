/*
 * 学科工具箱 · 江山时序站内守卫
 *
 * 这个页面的全部资源都来自 APK 内部（虚拟源 content.stb.local），学生平板上
 * 不允许任何一次外站跳转。这里在页面层再加一道兜底：
 *   1. 点击 / 中键 / 表单提交到外站时直接吃掉事件，并通知原生侧弹一句提示；
 *   2. window.open 一律返回 null；
 *   3. 左上角「江山时序」不再导航，改为把地图重置到初始视图；
 *   4. 暴露 __stbSetTheme，让原生侧跟随 App 深浅色切换外围界面。
 *
 * 原生 WebView 还会在 shouldOverrideUrlLoading 里做同样的拦截，两层都在，
 * 页面里的脚本失效时也不会漏出去。
 */
(function () {
  'use strict';

  var LOCAL_HOST = 'content.stb.local';
  var pageZoom = 1;
  var MIN_PAGE_ZOOM = 0.5;
  var MAX_PAGE_ZOOM = 2;

  function toUrl(href) {
    try {
      return new URL(href, location.href);
    } catch (_) {
      return null;
    }
  }

  function isExternal(href) {
    var u = toUrl(href);
    if (!u) return true;
    if (u.protocol === 'data:' || u.protocol === 'blob:') return false;
    return u.host !== LOCAL_HOST;
  }

  function notifyBlocked(href) {
    try {
      if (window.StbJiangshan && typeof StbJiangshan.blocked === 'function') {
        StbJiangshan.blocked(String(href || ''));
      }
    } catch (_) {}
  }

  function swallow(e, href) {
    e.preventDefault();
    e.stopPropagation();
    if (typeof e.stopImmediatePropagation === 'function') e.stopImmediatePropagation();
    notifyBlocked(href);
  }

  document.addEventListener(
    'click',
    function (e) {
      var a = e.target && e.target.closest ? e.target.closest('a[href]') : null;
      if (!a) return;
      var href = a.getAttribute('href') || '';
      if (!href || href.charAt(0) === '#') return;
      if (isExternal(a.href)) swallow(e, a.href);
    },
    true
  );

  document.addEventListener(
    'auxclick',
    function (e) {
      if (e.button !== 1) return;
      var a = e.target && e.target.closest ? e.target.closest('a[href]') : null;
      if (!a) return;
      if (isExternal(a.href)) swallow(e, a.href);
    },
    true
  );

  document.addEventListener(
    'submit',
    function (e) {
      var form = e.target;
      if (!form || !form.action) return;
      if (isExternal(form.action)) swallow(e, form.action);
    },
    true
  );

  try {
    window.open = function () {
      notifyBlocked('window.open');
      return null;
    };
  } catch (_) {}

  function resetHome() {
    var app = window.atlasApp;
    if (!app) return false;
    // 顺序：先收掉覆盖层与选中态，再跳年份/复位镜头，避免旧卡片在新朝代上闪一下。
    try {
      if (typeof app.stopChallenge === 'function') app.stopChallenge(true);
    } catch (_) {}
    try {
      if (typeof app._clearActivePerson === 'function') app._clearActivePerson();
    } catch (_) {}
    try {
      if (typeof app.clearCustomRoute === 'function') app.clearCustomRoute();
    } catch (_) {}
    try {
      if (typeof app.closeGenealogyCard === 'function') {
        app.closeGenealogyCard({ skipMilestoneRestore: true });
      }
    } catch (_) {}
    try {
      if (typeof app.closeMilestoneBalloon === 'function') app.closeMilestoneBalloon();
    } catch (_) {}
    try {
      if (typeof app._closeQuickSearch === 'function') app._closeQuickSearch();
    } catch (_) {}
    try {
      if (typeof app.stopAutoplay === 'function') app.stopAutoplay();
    } catch (_) {}
    try {
      if (typeof app.jumpToYear === 'function') {
        var first = app.dynasties && app.dynasties[0];
        var startYear = first && typeof first.focusYear === 'number' ? first.focusYear : app.minYear;
        app.jumpToYear(startYear);
      }
    } catch (_) {}
    try {
      if (typeof app.resetCamera === 'function') app.resetCamera();
    } catch (_) {}
    return true;
  }

  window.__stbResetHome = resetHome;

  /**
   * Android WebView 里 CSS 的 100vh / 100dvh 可能被解析成 0（innerHeight 是正常的），
   * 结果 #atlas-shell 高度坍缩成 0，地图只露出 36px 的顶栏。原站是给浏览器写的，
   * 这里在原生宿主里改用显式像素高度，并在窗口尺寸变化时同步；纯浏览器预览不干预。
   */
  function fitHostHeight() {
    if (!window.StbJiangshan) return false;
    // CSS zoom 生效后 window.innerWidth/Height 会按 zoom 反向放大，真正的可见区域
    // 在 visualViewport 里；优先用它，页面缩放后右下角才不会被裁掉。
    var vv = window.visualViewport;
    var w = Math.round((vv && vv.width) || window.innerWidth || 0);
    var h = Math.round((vv && vv.height) || window.innerHeight || 0);
    if (!h) h = Math.round(document.documentElement.clientHeight || 0);
    if (!h || h < 40 || !w) return false;
    var html = document.documentElement;
    var body = document.body;
    var shell = document.getElementById('atlas-shell');
    var layoutW = Math.floor(w / pageZoom);
    var layoutH = Math.floor(h / pageZoom);
    // 放大时给右侧/底部留 3px 余量：CSS zoom 的亚像素取整会把 340px 侧栏推出视口几个像素。
    if (pageZoom > 1) {
      layoutW -= 3;
      layoutH -= 3;
    }
    if (html) {
      html.style.width = layoutW + 'px';
      html.style.height = h + 'px';
    }
    if (body) {
      body.style.width = layoutW + 'px';
      body.style.height = h + 'px';
    }
    if (shell) {
      // zoom 是作用在 #atlas-shell 上的页面缩放；布局宽高要先除以 zoom，
      // 乘回去之后才正好等于 WebView 的可见视口。html/body 的宽度也要同步，
      // 否则 zoom < 1 时 body 会先把内容裁到更窄的宽度，右侧留白。
      shell.style.width = layoutW + 'px';
      shell.style.height = layoutH + 'px';
    }
    return true;
  }

  window.__stbFitHeight = fitHostHeight;

  /**
   * App 顶栏的缩放按钮只缩网页，不碰地图相机。
   *
   * 缩放 #atlas-shell 而不是 documentElement：这样顶栏、侧栏、时间轴、地图
   * 作为一整页等比放大，WebView 自身不需要开 pinch/zoom 控件，地图的双指拖动
   * 仍然归页面自己处理。宽高先除以 zoom，避免放大后右下角被裁掉。
   */
  function setPageZoom(percent) {
    var value = Number(percent);
    if (!Number.isFinite(value)) value = 100;
    pageZoom = Math.max(MIN_PAGE_ZOOM, Math.min(MAX_PAGE_ZOOM, value / 100));
    var shell = document.getElementById('atlas-shell');
    if (shell) {
      shell.style.zoom = pageZoom === 1 ? '' : String(pageZoom);
    }
    fitHostHeight();
    return Math.round(pageZoom * 100);
  }

  window.__stbSetPageZoom = setPageZoom;
  window.__stbGetPageZoom = function () {
    return Math.round(pageZoom * 100);
  };

  function scheduleHeightFit() {
    [0, 50, 200, 600, 1200].forEach(function (ms) {
      setTimeout(fitHostHeight, ms);
    });
  }

  window.__stbSetTheme = function (dark) {
    document.documentElement.setAttribute('data-theme', dark ? 'dark' : 'light');
    var meta = document.querySelector('meta[name="theme-color"]');
    if (meta) meta.setAttribute('content', dark ? '#12140f' : '#f3eee4');
    return true;
  };

  function bindHome() {
    var home = document.getElementById('act-home');
    if (!home || home.__stbBound) return;
    home.__stbBound = true;
    home.addEventListener(
      'click',
      function (e) {
        e.preventDefault();
        e.stopPropagation();
        if (typeof e.stopImmediatePropagation === 'function') e.stopImmediatePropagation();
        resetHome();
      },
      true
    );
    home.setAttribute('title', '回到初始视图');
    home.setAttribute('aria-label', '回到初始视图');
  }

  function notifyReady() {
    try {
      if (window.StbJiangshan && typeof StbJiangshan.ready === 'function') StbJiangshan.ready();
    } catch (_) {}
  }

  function boot() {
    scheduleHeightFit();
    bindHome();
    var tries = 0;
    var timer = setInterval(function () {
      var app = window.atlasApp;
      if (app && app._bootDone) {
        clearInterval(timer);
        scheduleHeightFit();
        bindHome();
        notifyReady();
      } else if (++tries > 180) {
        clearInterval(timer);
        notifyReady();
      }
    }, 100);
  }

  window.addEventListener('resize', scheduleHeightFit);
  window.addEventListener('orientationchange', scheduleHeightFit);
  if (window.visualViewport && typeof window.visualViewport.addEventListener === 'function') {
    window.visualViewport.addEventListener('resize', scheduleHeightFit);
  }
  // defer 脚本执行时 DOM 已解析；先试一次，别等 DOMContentLoaded。
  scheduleHeightFit();

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', boot, { once: true });
  } else {
    boot();
  }
})();