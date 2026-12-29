// SPDX-License-Identifier: AGPL-3.0-only
// From CouchSubs tv-webos/index.html (commit 556cb4d): on an LG TV whose page is narrower than 1920 the viewport must be
// the screen's own width while the page is still being parsed; changing it later did nothing on a 43LH590V.
(function () {
  try {
    var s = window.screen || {};
    if (window.PalmSystem && s.width > 0 && s.height > 0 && s.width < 1920) {
      document.write('<meta name="viewport" content="width=device-width">');
      window.CGT_EARLY_VIEWPORT = 1;
    }
  } catch (e) {}
})();
