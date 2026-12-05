/* The theme. The page follows the system's light or dark setting until the reader switches with the button in the
   header. Each press switches to the other theme, so every press changes what the page looks like. A switch to the
   system's own theme is no pick: the page follows the system again and nothing is kept. Any other pick is kept in
   this browser under the site's own key and put on the page here, in the head, before the page is first drawn, so
   the other theme never shows first. Without this file the page follows the system, and the button is not shown. */
(function () {
  "use strict";
  var KEY = "hopscreen-site-theme";
  var root = document.documentElement;
  var system = window.matchMedia && window.matchMedia("(prefers-color-scheme: dark)");

  function stored() {
    try {
      var choice = window.localStorage.getItem(KEY);
      return choice === "light" || choice === "dark" ? choice : "system";
    } catch (e) {
      return "system";  // storage is turned off: follow the system
    }
  }

  function systems() {
    return system && system.matches ? "dark" : "light";
  }

  // the theme on show: the reader's pick, or the system's
  function shown() {
    var choice = root.getAttribute("data-theme");
    return choice === "light" || choice === "dark" ? choice : systems();
  }

  function other() {
    return shown() === "dark" ? "light" : "dark";
  }

  function apply(choice) {
    if (choice === "system") root.removeAttribute("data-theme");
    else root.setAttribute("data-theme", choice);
    // the browser's own parts (scroll bars, the canvas) take the page's scheme; its bars stay ink, as the header does
    root.style.colorScheme = choice === "system" ? "" : choice;
    var schemes = document.querySelector('meta[name="color-scheme"]');
    if (schemes) schemes.setAttribute("content", choice === "system" ? "light dark" : choice);
  }

  function wire() {
    var buttons = document.querySelectorAll("[data-theme-switch]");
    function name() {
      Array.prototype.forEach.call(buttons, function (button) {
        var text = button.getAttribute("data-to-" + other());
        button.setAttribute("aria-label", text);
        button.setAttribute("title", text);
      });
    }
    name();
    // while the page follows the system, a change of the system's theme changes what a press does
    if (system && system.addEventListener) system.addEventListener("change", name);
    else if (system && system.addListener) system.addListener(name);
    Array.prototype.forEach.call(buttons, function (button) {
      button.addEventListener("click", function () {
        var to = other(), choice = to === systems() ? "system" : to;
        apply(choice);
        try {
          if (choice === "system") window.localStorage.removeItem(KEY);
          else window.localStorage.setItem(KEY, choice);
        } catch (e) { /* not kept: the pick lasts until the page is left */ }
        name();
      });
    });
  }

  apply(stored());
  root.classList.add("can-switch-theme");
  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", wire);
  else wire();
})();

/* The "See it" gallery. Without this file both strips show one after the other and the tabs and arrows are not shown.
   It does three things: the two tabs (a tablist with the arrow keys), the two arrows under each strip, with a dot for
   each screen between them (the arrows are disabled at the start and the end and mirrored by the page's direction, the
   dots jump to their screen), the shot in the middle of a strip, which the stylesheet shows at full size, and the phone screenshots' theme, which follows
   the page's switch and not only the system, so only the shown theme's files load. Smooth scrolling is the
   stylesheet's, and only for readers who allow motion. */
(function () {
  "use strict";
  var root = document.documentElement;
  var system = window.matchMedia && window.matchMedia("(prefers-color-scheme: dark)");

  // the distance from one item's middle to the next one's: the item's width and the gap
  function unit(reel) {
    var item = reel.querySelector("li");
    return item.offsetWidth + (parseFloat(window.getComputedStyle(reel).columnGap) || 0);
  }

  // STYLE HOOK: how far one press of an arrow moves a strip, in pixels, towards its end (direction 1) or its start
  // (direction -1). The style is "focus", which shows one shot in the middle, so one press moves by one item.
  function place(reel, direction) {
    return direction * unit(reel);
  }

  function theme() {
    var choice = root.getAttribute("data-theme");
    return choice === "light" || choice === "dark" ? choice : (system && system.matches ? "dark" : "light");
  }

  // the phone screenshots in the shown theme; the <picture> sources are switched off, as they follow the system only
  function syncShots() {
    var want = theme() === "dark" ? "data-dark" : "data-light";
    Array.prototype.forEach.call(document.querySelectorAll("picture > source[media]"), function (source) {
      source.media = "not all";
    });
    Array.prototype.forEach.call(document.querySelectorAll("img[data-light][data-dark]"), function (img) {
      var file = img.getAttribute(want);
      if (img.getAttribute("src") !== file) img.setAttribute("src", file);
    });
  }

  function panels() {
    return document.querySelectorAll('[role="tabpanel"]');
  }

  // the item in the middle, counted from the start of the strip (scrollLeft is 0 or below at the start, either way)
  function current(reel) {
    var items = reel.querySelectorAll("li").length;
    var at = Math.abs(reel.scrollLeft);
    if (at + reel.clientWidth >= reel.scrollWidth - 1) return items - 1;
    return Math.min(Math.max(Math.round(at / unit(reel)), 0), items - 1);
  }

  // the arrows, the dots and the shot in focus of a panel
  function update(panel) {
    var reel = panel.querySelector(".reel");
    if (!reel.clientWidth) return;
    var index = current(reel), last = reel.querySelectorAll("li").length - 1;
    panel.querySelector(".reel-prev").disabled = index <= 0;
    panel.querySelector(".reel-next").disabled = index >= last;
    Array.prototype.forEach.call(reel.querySelectorAll("li"), function (item, i) {
      item.classList.toggle("is-on", i === index);
    });
    Array.prototype.forEach.call(panel.querySelectorAll(".dot"), function (dot, i) {
      if (i === index) dot.setAttribute("aria-current", "true");
      else dot.removeAttribute("aria-current");
    });
  }

  function wirePanel(panel) {
    var reel = panel.querySelector(".reel");
    var buttons = [panel.querySelector(".reel-prev"), panel.querySelector(".reel-next")];
    function sign() {
      return window.getComputedStyle(reel).direction === "rtl" ? -1 : 1;
    }
    function step(direction) {
      reel.scrollBy({ left: sign() * place(reel, direction) });
    }
    buttons.forEach(function (button, index) {
      button.addEventListener("click", function () { step(index === 0 ? -1 : 1); });
    });
    Array.prototype.forEach.call(panel.querySelectorAll(".dot"), function (dot, i) {
      dot.addEventListener("click", function () {
        reel.scrollTo({ left: sign() * i * unit(reel) });
      });
    });
    reel.addEventListener("keydown", function (event) {
      var direction = event.key === "ArrowRight" ? 1 : event.key === "ArrowLeft" ? -1 : 0;
      if (!direction) return;
      event.preventDefault();
      step(direction * sign());
    });
    reel.addEventListener("scroll", function () {
      update(panel);
      // a button that has just been disabled keeps no focus: hand it to the other one
      buttons.forEach(function (button, index) {
        if (button.disabled && document.activeElement === button && !buttons[1 - index].disabled) buttons[1 - index].focus();
      });
    }, { passive: true });
    update(panel);
  }

  function wireTabs() {
    var tabs = Array.prototype.slice.call(document.querySelectorAll('[role="tab"]'));
    function select(tab, focus) {
      tabs.forEach(function (other) {
        var on = other === tab;
        other.setAttribute("aria-selected", on ? "true" : "false");
        other.tabIndex = on ? 0 : -1;
        document.getElementById(other.getAttribute("aria-controls")).classList.toggle("on", on);
      });
      if (focus) tab.focus();
      Array.prototype.forEach.call(panels(), update);
    }
    tabs.forEach(function (tab, index) {
      tab.addEventListener("click", function () { select(tab, false); });
      tab.addEventListener("keydown", function (event) {
        var sign = window.getComputedStyle(tab.parentNode).direction === "rtl" ? -1 : 1, to = -1;
        if (event.key === "ArrowRight") to = index + sign;
        else if (event.key === "ArrowLeft") to = index - sign;
        else if (event.key === "Home") to = 0;
        else if (event.key === "End") to = tabs.length - 1;
        if (to < 0 && event.key !== "ArrowLeft" && event.key !== "ArrowRight") return;
        event.preventDefault();
        select(tabs[(to + tabs.length) % tabs.length], true);
      });
    });
  }

  function wire() {
    Array.prototype.forEach.call(panels(), wirePanel);
    wireTabs();
    syncShots();
    window.addEventListener("resize", function () { Array.prototype.forEach.call(panels(), update); });
  }

  root.classList.add("can-reel");
  if (window.MutationObserver) new MutationObserver(syncShots).observe(root, { attributes: true, attributeFilter: ["data-theme"] });
  if (system && system.addEventListener) system.addEventListener("change", syncShots);
  else if (system && system.addListener) system.addListener(syncShots);
  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", wire);
  else wire();
})();
