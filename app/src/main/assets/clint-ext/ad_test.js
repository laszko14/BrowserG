// „Test reklam i okien”: na czas testu dołącza do stron `ad_test_page.js` i `ad_test_scan.js` i liczy żądania do obcych serwerów.
// Do aplikacji idą tylko nazwy serwerów i plików skryptów, bez parametrów adresu.
var ClintAdTest = (function () {
  var EVERY_MS = 2000;
  var MAX_NOTES = 600;
  var IDS = ["browserg-ad-page", "browserg-ad-scan"];
  var VIDEO_AD = /(^|[\/_.-])(vast|vmap|vpaid|preroll|pre-roll|ima3|adsmanager|adtag)([\/_.-]|\d|$)/i;
  var current = null;

  function hostOf(url) {
    try {
      var u = new URL(url);
      return /^(https?|wss?):$/.test(u.protocol) ? u.hostname.toLowerCase() : "";
    } catch (e) { return ""; }
  }

  /** Serwer i nazwa pliku. Losowe ciągi w nazwie bywają tokenami, więc odpadają. */
  function scriptOf(url) {
    var host = hostOf(url);
    if (!host) return "";
    var file = "";
    try { file = decodeURIComponent(new URL(url).pathname.split("/").pop()); } catch (e) {}
    return /^[\w.-]{1,40}\.m?js$/i.test(file) && !/[a-z0-9]{20,}/i.test(file) ? host + "/" + file : host;
  }

  /** Zostawia ze zgłoszenia strony tylko znane pola, krótkie i bez pełnych adresów. */
  function clean(d) {
    function text(v, max) { return typeof v === "string" ? v.replace(/[\r\n\t]+/g, " ").slice(0, max) : ""; }
    function number(v) { return typeof v === "number" && isFinite(v) ? Math.round(v) : 0; }
    var out = { t: text(d.t, 10), at: number(d.at) };
    if (d.url !== undefined) out.host = hostOf(text(d.url, 4000));
    if (d.link) out.link = hostOf(text(d.link, 4000));
    if (Array.isArray(d.scripts)) {
      var last = "";
      out.scripts = d.scripts.slice(0, 6).map(function (s) { return scriptOf(text(s, 4000)); })
        .filter(function (s) { var fresh = s && s !== last; last = s; return fresh; });
    }
    ["how", "type", "what", "kind", "place", "el", "layer", "under"].forEach(function (key) { if (d[key]) out[key] = text(d[key], 80); });
    ["w", "h", "share"].forEach(function (key) { if (d[key]) out[key] = number(d[key]); });
    ["touch", "refused", "blank"].forEach(function (key) { if (d[key]) out[key] = true; });
    return out;
  }

  /** Żądania strony do obcych serwerów: ile, ile zablokowanych, czy silnik uważa je za reklamę. */
  function requestCounter() {
    var hosts = new Map();
    function entry(d) {
      if (d.tabId < 0 || d.incognito || d.type === "main_frame") return null;
      var host = hostOf(d.url);
      var chain = d.frameAncestors || [];
      var page = hostOf(chain.length ? chain[chain.length - 1].url : d.documentUrl || d.originUrl || "");
      if (!host || !page || host === page) return null;
      var key = d.tabId + " " + host;
      if (!hosts.has(key)) {
        if (hosts.size >= 2000) return null;
        hosts.set(key, { tab: d.tabId, host: host, page: page, all: 0, blocked: 0, ad: false, video: false, types: {}, dirty: false });
      }
      var item = hosts.get(key);
      item.dirty = true;
      var classes = d.urlClassification ? [].concat(d.urlClassification.firstParty || [], d.urlClassification.thirdParty || []) : [];
      if (classes.indexOf("tracking_ad") >= 0) item.ad = true;
      try { if (VIDEO_AD.test(new URL(d.url).pathname)) item.video = true; } catch (e) {}
      item.types[d.type] = (item.types[d.type] || 0) + 1;
      return item;
    }
    return {
      done: function (d) { var item = entry(d); if (item) item.all++; },
      failed: function (d) {
        var item = entry(d);
        if (!item) return;
        item.all++;
        if (/^NS_ERROR_(ABORT|TRACKING_URI|BLOCKED_BY_POLICY|MALWARE_URI|PHISHING_URI|UNWANTED_URI|HARMFUL_URI|HARMFULADDON_URI)$/.test(d.error || "")) item.blocked++;
      },
      // Bloker potrafi zamiast odmowy podstawić własny, pusty plik.
      redirected: function (d) {
        if (!/^(moz-extension|data):/.test(d.redirectUrl || "")) return;
        var item = entry(d);
        if (item) { item.all++; item.blocked++; }
      },
      take: function () {
        return Array.from(hosts.values()).filter(function (item) { return item.dirty; }).map(function (item) {
          item.dirty = false;
          return { tab: item.tab, host: item.host, all: item.all, blocked: item.blocked, ad: item.ad, video: item.video, types: Object.keys(item.types) };
        });
      }
    };
  }

  function unregister() {
    return browser.scripting.unregisterContentScripts({ ids: IDS }).catch(function () {});
  }

  function start(post) {
    stop();
    var run = current = { post: post, notes: [], count: 0, net: requestCounter() };
    var filter = { urls: ["<all_urls>"] };
    browser.webRequest.onCompleted.addListener(run.net.done, filter);
    browser.webRequest.onErrorOccurred.addListener(run.net.failed, filter);
    browser.webRequest.onBeforeRedirect.addListener(run.net.redirected, filter);
    run.timer = setInterval(flush, EVERY_MS, run);
    unregister().then(function () {
      if (current !== run) return;
      return browser.scripting.registerContentScripts([
        // Kolejność ma znaczenie: odbiorca musi słuchać, zanim strona cokolwiek zgłosi.
        { id: IDS[1], js: ["ad_test_scan.js"], matches: ["<all_urls>"], runAt: "document_start", allFrames: true, matchOriginAsFallback: true, persistAcrossSessions: false },
        { id: IDS[0], js: ["ad_test_page.js"], matches: ["<all_urls>"], runAt: "document_start", allFrames: true, matchOriginAsFallback: true, persistAcrossSessions: false, world: "MAIN" }
      ]);
    }).then(function () {
      if (current === run) post({ k: "adtest", ready: true });
      else if (!current) unregister();
    }, function (e) {
      if (current === run) post({ k: "adtest", ready: true, failure: String((e && e.name) || "Error") });
    });
  }

  function flush(run) {
    var net = run.net.take();
    if (!run.notes.length && !net.length) return;
    run.post({ k: "adtest", notes: run.notes.splice(0), net: net });
  }

  function stop() {
    var run = current;
    if (!run) return;
    current = null;
    clearInterval(run.timer);
    flush(run);
    browser.webRequest.onCompleted.removeListener(run.net.done);
    browser.webRequest.onErrorOccurred.removeListener(run.net.failed);
    browser.webRequest.onBeforeRedirect.removeListener(run.net.redirected);
    unregister();
    run.post({ k: "adtest", done: true });
  }

  /** Zgłoszenie z karty. Odpowiedź mówi stronie, czy szukać dalej. */
  function note(d, sender) {
    var run = current;
    if (!run || !d || !sender.tab || sender.tab.incognito) return false;
    if (d.t === "alive") return true;
    if (run.count >= MAX_NOTES) return true;
    run.count++;
    var item = clean(d);
    item.tab = sender.tab.id;
    item.frame = sender.frameId ? hostOf(sender.url || "") || "ramka bez adresu" : "";
    run.notes.push(item);
    return true;
  }

  if (typeof browser !== "undefined") {
    browser.runtime.onMessage.addListener(function (msg, sender) {
      if (msg && msg.k === "adtest") return Promise.resolve(note(msg.d, sender));
    });
  }

  return { start: start, stop: stop, clean: clean, scriptOf: scriptOf, requestCounter: requestCounter };
})();
if (typeof module !== "undefined") module.exports = ClintAdTest;
