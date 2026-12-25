// „Test reklam i okien”: odizolowany świat rozszerzenia. Opisuje dotknięte miejsce i szuka reklam widocznych na stronie.
// Nie czyta tekstu strony. Adresy skraca do nazwy serwera i pliku dopiero tło (`ad_test.js`).
(function () {
  if (window.__bgAdTest) return;
  window.__bgAdTest = true;
  var EVERY_MS = 3000;
  var MOVE_PX = 12;
  var MAX_ADS = 80;
  var CLEAR = /^(transparent|rgba\(\d+, \d+, \d+, 0\))$/;
  var sent = {};
  var ads = 0;
  var press = null;

  function send(data) {
    try { return browser.runtime.sendMessage({ k: "adtest", d: data }); } catch (e) { return Promise.reject(e); }
  }

  /** Krótka nazwa elementu, która przydaje się do własnej reguły w blokerze. */
  function nameOf(el) {
    var id = /^[\w-]{1,40}$/.test(el.id) ? "#" + el.id : "";
    var classes = id ? [] : Array.from(el.classList).filter(function (c) { return /^[\w-]{1,30}$/.test(c); }).slice(0, 2);
    return el.localName + id + classes.map(function (c) { return "." + c; }).join("");
  }

  function hasLook(el) {
    var style = getComputedStyle(el);
    if (Number(style.opacity) < 0.1 || style.visibility !== "visible") return false;
    if (!CLEAR.test(style.backgroundColor) || style.backgroundImage !== "none") return true;
    if (/^(img|video|iframe|canvas|svg|picture|button|input|object|embed)$/.test(el.localName)) return true;
    return Array.from(el.childNodes).some(function (n) { return n.nodeType === 3 && n.data.trim(); });
  }

  /** Czy element naprawdę coś pokazuje. Przezroczysty przodek ukrywa całość. */
  function visibleContent(el) {
    for (var up = el; up && up !== document.documentElement; up = up.parentElement) {
      if (Number(getComputedStyle(up).opacity) < 0.1) return false;
    }
    if (hasLook(el)) return true;
    return Array.from(el.querySelectorAll("*")).slice(0, 60).some(function (child) {
      var box = child.getBoundingClientRect();
      return box.width > 4 && box.height > 4 && hasLook(child);
    });
  }

  function layerOf(el) {
    for (var up = el, i = 0; up && up !== document.body && i < 6; up = up.parentElement, i++) {
      if (/^(fixed|absolute|sticky)$/.test(getComputedStyle(up).position)) return up;
    }
    return null;
  }

  function share(box) {
    var w = Math.max(0, Math.min(box.right, innerWidth) - Math.max(box.left, 0));
    var h = Math.max(0, Math.min(box.bottom, innerHeight) - Math.max(box.top, 0));
    return innerWidth && innerHeight ? Math.round(w * h * 100 / (innerWidth * innerHeight)) : 0;
  }

  function describePress(event) {
    var el = event.composedPath()[0];
    if (!el || el.nodeType !== 1) el = document.elementFromPoint(event.clientX, event.clientY);
    if (!el) return null;
    var link = el.closest("a[href], area[href]");
    var layer = layerOf(el);
    var out = { t: "tap", at: Date.now(), el: nameOf(el), link: link ? link.href : "", blank: !!(link && link.target && !/^_(self|parent|top)$/i.test(link.target)), layer: "", share: 0, under: "" };
    if (layer && !visibleContent(layer)) {
      out.layer = nameOf(layer);
      out.share = share(layer.getBoundingClientRect());
      var below = document.elementsFromPoint(event.clientX, event.clientY).find(function (e) { return !layer.contains(e) && !e.contains(layer); });
      if (below) out.under = below.localName;
    }
    return out;
  }

  addEventListener("pointerdown", function (event) {
    press = null;
    if (!event.isTrusted) return;
    try { press = { x: event.clientX, y: event.clientY, note: describePress(event) }; } catch (e) {}
    // Okno potrafi otworzyć się już przy dotknięciu, więc opis nie może czekać na puszczenie palca.
    if (press && press.note) send(press.note).catch(function () {});
  }, true);
  addEventListener("pointercancel", function () {
    // Palec przewijał stronę, a nie dotykał.
    if (press && press.note) send({ t: "scroll", at: press.note.at }).catch(function () {});
    press = null;
  }, true);
  addEventListener("pointerup", function (event) {
    if (press && press.note && Math.hypot(event.clientX - press.x, event.clientY - press.y) > MOVE_PX) send({ t: "scroll", at: press.note.at }).catch(function () {});
    press = null;
  }, true);

  document.addEventListener("browserg-ad-test", function (event) {
    var data;
    try { data = JSON.parse(event.detail); } catch (e) { return; }
    if (data && /^(open|hook|ask)$/.test(data.t)) send(data).catch(function () {});
  });

  function foreign(url) {
    try {
      var u = new URL(url, document.baseURI);
      return /^https?:$/.test(u.protocol) && u.hostname !== location.hostname;
    } catch (e) { return false; }
  }

  function placeOf(el, box) {
    var layer = layerOf(el);
    var pinned = layer && /^(fixed|sticky)$/.test(getComputedStyle(layer).position);
    if (share(box) >= 60 && layer) return "cover";
    if (!pinned) return layer ? "layer" : "page";
    if (box.top > innerHeight / 2) return "bottom";
    return "top";
  }

  function add(kind, el, url) {
    var box = el.getBoundingClientRect();
    var note = { t: "ad", kind: kind, at: Date.now(), el: nameOf(el), url: url || "", w: Math.round(box.width), h: Math.round(box.height), place: placeOf(el, box) };
    var key = [kind, note.el, note.url.split("?")[0], note.w, note.h].join(" ");
    if (sent[key] || ads >= MAX_ADS) return;
    sent[key] = true;
    ads++;
    send(note).catch(function () {});
  }

  function scan() {
    document.querySelectorAll("iframe").forEach(function (frame) {
      var url = frame.src || "";
      if (!foreign(url)) return;
      add("frame", frame, url);
    });
    document.querySelectorAll("a[href]").forEach(function (link) {
      if (!foreign(link.href)) return;
      var picture = link.querySelector("img, video, picture");
      var box = picture && picture.getBoundingClientRect();
      if (box && box.width >= 120 && box.height >= 40) add("banner", picture, link.href);
    });
    if (window !== top || !innerWidth) return;
    var layers = new Set();
    [0.05, 0.3, 0.5, 0.7, 0.95].forEach(function (y) {
      [0.1, 0.5, 0.9].forEach(function (x) {
        document.elementsFromPoint(innerWidth * x, innerHeight * y).slice(0, 4).forEach(function (el) {
          var layer = layerOf(el);
          if (layer) layers.add(layer);
        });
      });
    });
    layers.forEach(function (layer) {
      var part = share(layer.getBoundingClientRect());
      var fixed = getComputedStyle(layer).position === "fixed";
      var seen = visibleContent(layer);
      if (!seen && part >= 20) add("clear", layer, "");
      else if (seen && fixed && part >= 5) add("float", layer, "");
    });
  }

  function loop() {
    try { scan(); } catch (e) {}
    send({ t: "alive" }).then(function (on) { if (on) setTimeout(loop, EVERY_MS); }, function () {});
  }
  if (document.readyState === "loading") addEventListener("DOMContentLoaded", function () { setTimeout(loop, 500); }, { once: true });
  else loop();
})();
