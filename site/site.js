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
