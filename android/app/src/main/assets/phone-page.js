/* Rödd on the phone: the page's settings are the desktop's, and none of it fits a phone. The app injects this
   into Rödd's own page (and only there): the settings button opens the app's own phone settings instead, and
   if the page's dialog is opened some other way, its desktop-only fields are hidden. The page and the desktop
   are not changed: this runs only inside the app, where window.RoddAndroid exists. */
(function () {
  "use strict";
  if (!window.RoddAndroid || window.__roddPhonePage) return;
  window.__roddPhonePage = true;

  // The desktop-only fields of the page's settings (ids in the page's own index.html). The wrapper that hides
  // is the nearest .field (or the field itself).
  var DESKTOP_ONLY = [
    "conn-field", "transport-field", "audio-input", "audio-output-field", "playback-buffer-field",
    "gate-field", "rodd-mind", "instructions", "voice"
  ];

  function hideDesktopOnly() {
    DESKTOP_ONLY.forEach(function (id) {
      var el = document.getElementById(id);
      if (!el) return;
      var box = el.closest ? (el.closest(".field-row") || el.closest(".field") || el) : el;
      // Write only what is not already so: an unchanged write still queues a mutation record, and the
      // observer below watches these very attributes (0.5.3 froze the page in that loop).
      if (!box.hidden) box.hidden = true;
      if (box.style.display !== "none") box.style.display = "none";
    });
  }

  // The settings button: the phone's own screen, not the desktop dialog.
  document.addEventListener("click", function (e) {
    var t = e.target;
    var btn = t && t.closest ? t.closest("#settings-btn") : null;
    if (!btn || !window.RoddAndroid.openSettings) return;
    console.log("[rodd-phone] settings button -> phone settings");
    e.preventDefault();
    e.stopPropagation();
    e.stopImmediatePropagation();
    window.RoddAndroid.openSettings();
  }, true);

  hideDesktopOnly();
  console.log("[rodd-phone] settings redirect ready");
  var modal = document.getElementById("settings-modal");
  if (modal && window.MutationObserver) {
    var busy = false;
    var watch = new MutationObserver(function () {
      if (busy) return;
      busy = true;
      try { hideDesktopOnly(); } finally { watch.takeRecords(); busy = false; }   // our own writes are not news
    });
    watch.observe(modal, { attributes: true, childList: true, subtree: true });
  }
})();
