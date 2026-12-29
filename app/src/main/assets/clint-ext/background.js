(function () {
  var NATIVE = "clintBg";
  var cfg = { media: false, dnt: false, ds: null };
  var reg = null;
  var port = null;
  var bundled = false;
  var releaseFirstLoad;
  var firstBundle = new Promise(function (resolve) { releaseFirstLoad = resolve; });
  setTimeout(function () { bundled = true; releaseFirstLoad(); }, 3000);
  var EMPTY_JS = "data:application/javascript;charset=utf-8,";
  var EMPTY_CSS = "data:text/css;charset=utf-8,";
  var EMPTY_HTML = "data:text/html;charset=utf-8,";
  var FRESH_SECONDS = 604800;
  var typeMap = {
    main_frame: "document", sub_frame: "sub_frame", stylesheet: "stylesheet", script: "script",
    image: "image", imageset: "image", font: "font", object: "object", object_subrequest: "object",
    xmlhttprequest: "xhr", xhr: "xhr", fetch: "xhr", ping: "xhr", beacon: "xhr", csp_report: "other",
    media: "media", websocket: "websocket", speculative: "other", web_manifest: "other", other: "other"
  };
  var observed = { media: 1, xmlhttprequest: 1, xhr: 1, fetch: 1, other: 1, object: 1, object_subrequest: 1, sub_frame: 1 };
  var directMediaPath = /\.(mp4|m4v|webm|mkv|mov|ogv|3gp|3g2|avi|flv|f4v|wmv|mp3|m4a|aac|wav|flac|ogg|oga|opus|wma|weba|vtt|srt|m3u8|mpd)$/i;
  var segmentPath = /\.(ts|m4s|cmfv|cmfa)$/i;
  var segmentTypes = { "video/mp2t": 1, "video/vnd.dlna.mpeg-tts": 1, "video/iso.segment": 1, "audio/iso.segment": 1 };
  var nonMediaTypes = /^(text\/(html|css|javascript|ecmascript)|application\/(json|[\w.+-]+\+json|javascript|x-javascript|ecmascript|wasm|x-protobuf|grpc|xhtml\+xml)|image\/|font\/|application\/(font|x-font))/;
  var MIN_CAPTURE_BYTES = 24;
  var MAX_PENDING_CAPTURES = 512;
  var pendingCaptures = new Map();
  // Last top-level response per tab (status, bot challenge, Retry-After) and the hidden video search tabs that skip images.
  var pageInfo = new Map();
  var lightTabs = {};
  var heavyTypes = { image: 1, imageset: 1, media: 1, font: 1 };
  var lightTypes = { main_frame: 1, sub_frame: 1, image: 1, imageset: 1, media: 1 };
  var staticTypes = { image: 1, imageset: 1, font: 1 };
  var secondLevel = { co: 1, com: 1, org: 1, net: 1, gov: 1, edu: 1, ac: 1, or: 1, ne: 1, go: 1, gob: 1, mil: 1 };
  var iconFontHints = ["icon", "awesome", "glyph", "symbol", "material", "fa-", "fa5", "fa6", "dashicons", "bootstrap", "ionicons", "feather", "codicon"];
  var audioPath = /\.(mp3|aac|m4a|oga|ogg|opus|wav|flac|weba)$/;
  var videoPath = /\.(mp4|m4v|webm|mkv|mov|ogv|3gp|f4v|m3u8|mpd|m4s|ts)$/;
  var allowedFrameHosts = [
    "hcaptcha.com", "recaptcha.net", "challenges.cloudflare.com", "arkoselabs.com", "funcaptcha.com", "geetest.com",
    "stripe.com", "stripe.network", "paypal.com", "braintreegateway.com", "adyen.com", "checkout.com", "pay.google.com",
    "accounts.google.com", "appleid.apple.com", "login.microsoftonline.com", "login.live.com", "auth0.com", "okta.com",
    "google.com/maps", "openstreetmap.org", "spotify.com", "soundcloud.com", "bandcamp.com"
  ];
  var allowedFramePath = ["/recaptcha/", "/turnstile/", "/maps/embed", "/oauth", "/signin", "/login", "/sso/"];
  var allowedFrameHostPrefix = ["accounts.", "login.", "auth.", "sso.", "signin.", "secure.", "checkout.", "pay."];
  var adFrameHints = [
    "doubleclick", "googlesyndication", "googleadservices", "adservice", "adsystem", "adnxs", "taboola", "outbrain",
    "popads", "popcash", "propeller", "exoclick", "juicyads", "trafficjunky", "adsterra", "clickadu", "hilltopads",
    "revcontent", "mgid", "criteo", "pubmatic", "rubiconproject", "amazon-adsystem", "adform", "smartadserver", "openx"
  ];
  var playerHostHints = [
    "embed", "player", "stream", "vidsrc", "vidplay", "vidcloud", "vidmoly", "vidhide", "vidguard", "vidlink", "vidfast",
    "videasy", "filemoon", "streamwish", "streamtape", "doodstream", "dood.", "mixdrop", "voe.", "upstream", "primesrc",
    "2embed", "multiembed", "autoembed", "superembed", "moviesapi", "rabbitstream", "megacloud", "youtube.com",
    "youtube-nocookie.com", "youtu.be", "vimeo.com", "dailymotion.com", "twitch.tv", "streamable.com", "jwplatform.com",
    "jwpsrv.com", "brightcove", "wistia"
  ];
  var playerPathHints = ["/embed", "/player", "/e/", "/v/", "/play", "/watch", "/stream", "/video", "/iframe", "/tv/", "/movie/"];

  function send(msg) {
    try { return browser.runtime.sendNativeMessage(NATIVE, msg); } catch (e) { return Promise.reject(e); }
  }

  function pageUrlOf(d) {
    if (d.frameAncestors && d.frameAncestors.length) return d.frameAncestors[d.frameAncestors.length - 1].url;
    return d.documentUrl || d.originUrl || "";
  }

  function isHttp(u) {
    return u.indexOf("http://") === 0 || u.indexOf("https://") === 0;
  }

  function isWeb(u) {
    return isHttp(u) || u.indexOf("ws://") === 0 || u.indexOf("wss://") === 0;
  }

  function parse(u) {
    try { return new URL(u); } catch (e) { return null; }
  }

  function hostOf(u) {
    var p = parse(u);
    return p ? p.hostname.toLowerCase() : "";
  }

  function siteOf(h) {
    var p = h.split(".");
    if (p.length <= 2) return h;
    var tld = p[p.length - 1];
    var sld = p[p.length - 2];
    if (tld.length === 2 && secondLevel[sld]) return p.slice(-3).join(".");
    return p.slice(-2).join(".");
  }

  function skipped(ds, host) {
    if (!host || !ds.skip) return false;
    for (var i = 0; i < ds.skip.length; i++) {
      var s = ds.skip[i];
      if (host === s || host.endsWith("." + s)) return true;
    }
    return false;
  }

  function containsAny(text, list) {
    for (var i = 0; i < list.length; i++) {
      if (text.indexOf(list[i]) !== -1) return true;
    }
    return false;
  }

  function adHost(host) {
    var dotted = "." + host;
    for (var i = 0; i < adFrameHints.length; i++) {
      if (dotted.indexOf("." + adFrameHints[i]) !== -1) return true;
    }
    return false;
  }

  function hostAllowed(host, path) {
    for (var i = 0; i < allowedFrameHosts.length; i++) {
      var entry = allowedFrameHosts[i];
      var slash = entry.indexOf("/");
      if (slash === -1) {
        if (host === entry || host.endsWith("." + entry)) return true;
      } else {
        var h = entry.slice(0, slash);
        if ((host === h || host.endsWith("." + h)) && path.indexOf(entry.slice(slash)) === 0) return true;
      }
    }
    for (var j = 0; j < allowedFrameHostPrefix.length; j++) {
      if (host.indexOf(allowedFrameHostPrefix[j]) === 0) return true;
    }
    return containsAny(path, allowedFramePath);
  }

  function frameBlocked(d, url, pageHost) {
    if (d.parentFrameId !== 0 || !pageHost) return false;
    var host = url.hostname.toLowerCase();
    if (siteOf(host) === siteOf(pageHost)) return false;
    var path = url.pathname.toLowerCase();
    if (hostAllowed(host, path)) return false;
    if (containsAny(host, adFrameHints)) return true;
    if (containsAny(host, playerHostHints) || containsAny(path, playerPathHints)) return false;
    return true;
  }

  function fontBlocked(url) {
    var path = url.pathname.toLowerCase();
    return !containsAny(path, iconFontHints);
  }

  // Hidden video search tabs read only the page itself: frames of other sites are ads and widgets, except bot checks and sign-in.
  function foreignFrame(d) {
    if (d.type !== "sub_frame" || !isHttp(d.url)) return false;
    var url = parse(d.url);
    var pageHost = hostOf(pageUrlOf(d));
    if (!url || !pageHost) return false;
    var host = url.hostname.toLowerCase();
    return siteOf(host) !== siteOf(pageHost) && !hostAllowed(host, url.pathname.toLowerCase());
  }

  // Reads video tiles from downloaded HTML. DOMParser documents never run scripts or load anything.
  function readVideoPage(m) {
    var res = null;
    try {
      var doc = new DOMParser().parseFromString(m.html || "", "text/html");
      var shown = function () { return { visibility: "visible", display: "block", pointerEvents: "auto" }; };
      res = bgvsExtract(doc, new URL(m.url), { __bgvsWant: m.want || [], __bgvsHint: m.hint || null }, shown);
    } catch (e) {
      res = { error: String((e && e.message) || e).slice(0, 80) };
    }
    if (port) port.postMessage({ k: "videoPage", id: m.id, res: res });
  }

  function decide(d) {
    if (!bundled && d.type === "main_frame") return firstBundle.then(function () { return {}; });
    if (lightTabs[d.tabId] && (heavyTypes[d.type] || foreignFrame(d))) return { cancel: true };
    var ds = cfg.ds;
    if (!ds || !ds.on || d.tabId < 0 || d.type === "main_frame" || !isHttp(d.url)) return {};
    var pageHost = hostOf(pageUrlOf(d));
    if (skipped(ds, pageHost)) return {};
    var url = parse(d.url);
    if (!url) return {};
    var path = url.pathname.toLowerCase();
    switch (d.type) {
      case "image":
      case "imageset":
        if (ds.images) return { cancel: true };
        break;
      case "font":
        if (ds.fonts && fontBlocked(url)) return { cancel: true };
        break;
      case "media":
        if (ds.video && !audioPath.test(path)) return { cancel: true };
        break;
      case "xmlhttprequest":
      case "xhr":
      case "fetch":
      case "other":
        if (ds.video && videoPath.test(path)) return { cancel: true };
        break;
      case "script":
        if (ds.scripts) return { redirectUrl: EMPTY_JS };
        break;
      case "stylesheet":
        if (ds.css) return { redirectUrl: EMPTY_CSS };
        break;
      case "sub_frame":
        if (ds.frames && frameBlocked(d, url, pageHost)) return { redirectUrl: EMPTY_HTML };
        break;
    }
    return {};
  }

  function hasHeader(headers, name) {
    var n = name.toLowerCase();
    for (var i = 0; i < headers.length; i++) {
      if (headers[i].name.toLowerCase() === n) return true;
    }
    return false;
  }

  function wantsSaveData(d) {
    var ds = cfg.ds;
    if (!ds || !ds.on || !ds.header || d.tabId < 0 || !lightTypes[d.type] || !isHttp(d.url)) return false;
    var host = d.type === "main_frame" ? hostOf(d.url) : hostOf(pageUrlOf(d));
    return !skipped(ds, host);
  }

  function extendFreshness(d) {
    var ds = cfg.ds;
    if (!ds || !ds.on || !ds.cache || d.tabId < 0 || !staticTypes[d.type] || d.method !== "GET" || d.statusCode !== 200) return {};
    if (skipped(ds, hostOf(pageUrlOf(d)))) return {};
    var headers = d.responseHeaders || [];
    var cc = "";
    var out = [];
    for (var i = 0; i < headers.length; i++) {
      var h = headers[i];
      var n = h.name.toLowerCase();
      var v = h.value || "";
      if (n === "cache-control") { cc += v + ","; continue; }
      if (n === "expires") continue;
      if (n === "pragma" && /no-cache/i.test(v)) return {};
      if (n === "vary" && v.trim() === "*") return {};
      out.push(h);
    }
    if (/no-store|no-cache|private/i.test(cc)) return {};
    var m = /max-age=(\d+)/i.exec(cc);
    if (m && parseInt(m[1], 10) >= FRESH_SECONDS) return {};
    out.push({ name: "Cache-Control", value: "public, max-age=" + FRESH_SECONDS });
    return { responseHeaders: out };
  }

  var regChain = Promise.resolve();
  function registerBundle(code) {
    var registration = regChain.then(function () { return swapBundle(code); });
    regChain = registration.catch(function () {});
    return registration;
  }

  // Grubość ramki znacznika: wartość atrybutu to liczba px; kolor pochodzi ze zmiennej CSS ustawianej przez skrypt strony.
  function markerCss() {
    var out = "";
    for (var w = 2; w <= 8; w++) {
      var v = '[data-clint-video-marked-v1="' + w + '"]';
      out += v + ":not(:focus){outline:" + w + "px solid var(--clint-marker-color, #20be62) !important;outline-offset:-" + w + "px !important;}\n";
      out += "div" + v + '[data-clint-video-marker-frame-host-v1] > span[data-clint-video-marker-frame-v1][aria-hidden="true"][inert]:empty{border:' +
        w + "px solid var(--clint-marker-color, #20be62) !important;}\n";
    }
    return out;
  }

  async function swapBundle(code) {
    if (reg) {
      await reg.unregister();
      reg = null;
    }
    reg = await browser.contentScripts.register({
      matches: ["<all_urls>"],
      js: [{ code: code }],
      css: [{ code: `
        div[data-clint-video-marked-v1][data-clint-video-marker-frame-host-v1]:not(:focus):has(>
            span[data-clint-video-marker-frame-v1][aria-hidden="true"][inert]:empty) {
          outline: none !important;
        }
        div[data-clint-video-marked-v1][data-clint-video-marker-frame-host-v1] >
            span[data-clint-video-marker-frame-v1][aria-hidden="true"][inert]:empty {
          all: initial !important;
          display: block !important;
          position: absolute !important;
          inset: 0 !important;
          border: 3px solid #20be62 !important;
          box-sizing: border-box !important;
          pointer-events: none !important;
          z-index: 21 !important;
        }
        div[data-clint-video-marked-v1][data-clint-video-marker-frame-host-v1]:focus >
            span[data-clint-video-marker-frame-v1][aria-hidden="true"][inert]:empty {
          display: none !important;
        }
        div[data-clint-video-marker-frame-host-v1] > span[data-clint-video-marker-frame-v1]::before,
        div[data-clint-video-marker-frame-host-v1] > span[data-clint-video-marker-frame-v1]::after {
          content: none !important;
        }
        ${markerCss()}
      ` }],
      cssOrigin: "user",
      runAt: "document_start",
      allFrames: true,
      matchAboutBlank: true
    });
  }

  async function cookiesFor(m) {
    var out = "";
    try {
      var q = { url: m.url };
      if (m.storeId) q.storeId = m.storeId;
      var list;
      try {
        // partitionKey {} also returns partitioned (third-party embed) cookies; older Gecko rejects the key.
        list = await browser.cookies.getAll(Object.assign({ partitionKey: {} }, q));
      } catch (e2) {
        list = await browser.cookies.getAll(q);
      }
      // Unpartitioned cookies first; a partitioned cookie never repeats a name already taken (a wrong duplicate breaks logins).
      list.sort(function (a, b) { return (a.partitionKey ? 1 : 0) - (b.partitionKey ? 1 : 0); });
      var seen = {};
      out = list.filter(function (c) {
        if (!c.partitionKey) { seen[c.name] = true; return true; }
        if (Object.prototype.hasOwnProperty.call(seen, c.name)) return false;
        seen[c.name] = true;
        return true;
      }).map(function (c) { return c.name + "=" + c.value; }).join("; ");
    } catch (e) {}
    port.postMessage({ k: "cookiesRes", id: m.id, cookie: out });
  }

  function ckUrl(c) {
    return (c.secure ? "https://" : "http://") + c.domain.replace(/^\./, "") + c.path;
  }

  async function ckGetAll(url, storeId) {
    var q = { url: url };
    if (storeId) q.storeId = storeId;
    try {
      q.partitionKey = {};
      return await browser.cookies.getAll(q);
    } catch (e) {
      delete q.partitionKey;
      return await browser.cookies.getAll(q);
    }
  }

  async function ckList(m) {
    var list = await ckGetAll(m.url, m.storeId);
    return list.map(function (c) {
      return {
        name: c.name,
        value: c.value,
        domain: c.domain,
        hostOnly: !!c.hostOnly,
        path: c.path,
        secure: !!c.secure,
        httpOnly: !!c.httpOnly,
        exp: c.expirationDate || 0
      };
    });
  }

  async function ckRemove(m) {
    var list = await ckGetAll(m.url, m.storeId);
    var removed = 0;
    var failed = 0;
    for (var c of list) {
      try {
        var d = { url: ckUrl(c), name: c.name };
        if (c.storeId) d.storeId = c.storeId;
        if (c.partitionKey) d.partitionKey = c.partitionKey;
        if (c.firstPartyDomain) d.firstPartyDomain = c.firstPartyDomain;
        var r = await browser.cookies.remove(d);
        if (r) removed++; else failed++;
      } catch (e) { failed++; }
    }
    return { removed: removed, failed: failed };
  }

  async function ckSet(m) {
    var ok = 0;
    var failed = 0;
    var items = m.cookies || [];
    for (var c of items) {
      try {
        var d = {
          url: c.url,
          name: c.name,
          value: c.value,
          path: c.path || "/",
          secure: !!c.secure,
          httpOnly: !!c.httpOnly
        };
        if (c.domain) d.domain = c.domain;
        if (c.exp > 0) d.expirationDate = c.exp;
        if (m.storeId) d.storeId = m.storeId;
        var r = await browser.cookies.set(d);
        if (r) ok++; else failed++;
      } catch (e) { failed++; }
    }
    return { ok: ok, failed: failed };
  }

  async function ckSince(m) {
    if (!browser.browsingData) return false;
    var opts = { since: m.since || 0 };
    try {
      if (browser.browsingData.removeCookies) await browser.browsingData.removeCookies(opts);
      else await browser.browsingData.remove(opts, { cookies: true });
      return true;
    } catch (e) {
      return false;
    }
  }

  async function cookieOp(m) {
    var res = null;
    try {
      if (m.op === "list") res = await ckList(m);
      else if (m.op === "remove") res = await ckRemove(m);
      else if (m.op === "set") res = await ckSet(m);
      else if (m.op === "since") res = await ckSince(m);
    } catch (e) {}
    port.postMessage({ k: "ckRes", id: m.id, res: res });
  }

  async function installUnsigned(m) {
    var res = null;
    try {
      if (browser.clintAddons) res = await browser.clintAddons.installUnsigned(m.path);
      else res = { error: "unavailable" };
    } catch (e) {
      res = { error: String((e && e.message) || e) };
    }
    if (port) port.postMessage({ k: "unsignedRes", id: m.id, res: res });
  }

  function onNative(m) {
    if (!m) return;
    if (m.k === "bundle") {
      registerBundle(m.code).then(function () {
        save("clintBundle", m.code);
        bundled = true;
        releaseFirstLoad();
        if (port) port.postMessage({ k: "bundleOk", seq: m.seq });
      }, function () {
        bundled = false;
        if (port) port.postMessage({ k: "bundleFailed", seq: m.seq });
      });
    } else if (m.k === "cfg") {
      if (m.cfg) {
        cfg = m.cfg;
        save("clintCfg", JSON.stringify(m.cfg));
      }
    } else if (m.k === "light") {
      if (m.on) lightTabs[m.tab] = 1;
      else delete lightTabs[m.tab];
    } else if (m.k === "videoPage") {
      readVideoPage(m);
    } else if (m.k === "cookies") {
      cookiesFor(m);
    } else if (m.k === "ck") {
      cookieOp(m);
    } else if (m.k === "unsigned") {
      installUnsigned(m);
    } else if (m.k === "logs") {
      if (m.moved) ClintLogs.moved();
      else {
        var post = function (msg) { if (port) port.postMessage(msg); };
        if (m.on) ClintLogs.start(m.hz, post);
        else ClintLogs.stop();
        if (m.on && m.players) ClintPlayerProbe.start(post);
        else ClintPlayerProbe.stop();
      }
    } else if (m.k === "adtest") {
      if (m.on) ClintAdTest.start(function (msg) { if (port) port.postMessage(msg); });
      else ClintAdTest.stop();
    }
  }

  function save(key, value) {
    try { localStorage.setItem(key, value); } catch (e) {}
  }

  try {
    var cachedCfg = localStorage.getItem("clintCfg");
    if (cachedCfg) cfg = JSON.parse(cachedCfg);
    var cachedBundle = localStorage.getItem("clintBundle");
    if (cachedBundle) registerBundle(cachedBundle).then(function () { bundled = true; releaseFirstLoad(); }, function () {});
  } catch (e) {}

  var attempts = 0;
  function connect() {
    try {
      var p = browser.runtime.connectNative(NATIVE);
      port = p;
      p.onMessage.addListener(onNative);
      p.onDisconnect.addListener(function () {
        if (port === p) port = null;
        if (attempts++ < 40) setTimeout(connect, 500);
      });
      p.postMessage({ k: "ready" });
    } catch (e) {
      if (attempts++ < 40) setTimeout(connect, 500);
    }
  }
  connect();

  browser.runtime.onMessage.addListener(function (msg, sender) {
    if (msg && msg.k === "who" && sender && sender.tab) {
      send({ k: "tab", n: msg.n, tabId: sender.tab.id, storeId: sender.tab.cookieStoreId || "", page: pageInfo.get(sender.tab.id) || null });
    }
  });

  browser.webRequest.onResponseStarted.addListener(function (d) {
    if (d.tabId < 0) return;
    var info = { st: d.statusCode, cf: 0, ra: "" };
    (d.responseHeaders || []).forEach(function (h) {
      var n = h.name.toLowerCase();
      if (n === "cf-mitigated" && /challenge/i.test(h.value || "")) info.cf = 1;
      else if (n === "retry-after") info.ra = String(h.value || "").slice(0, 40);
    });
    pageInfo.delete(d.tabId);
    pageInfo.set(d.tabId, info);
    if (pageInfo.size > 200) pageInfo.delete(pageInfo.keys().next().value);
  }, { urls: ["<all_urls>"], types: ["main_frame"] }, ["responseHeaders"]);

  browser.webRequest.onBeforeRequest.addListener(decide, { urls: ["<all_urls>"] }, ["blocking"]);

  browser.webRequest.onBeforeSendHeaders.addListener(function (d) {
    var dnt = cfg.dnt && isWeb(d.url);
    var save = wantsSaveData(d);
    if (!dnt && !save) return {};
    var headers = d.requestHeaders || [];
    var changed = false;
    if (dnt && !hasHeader(headers, "DNT")) { headers.push({ name: "DNT", value: "1" }); changed = true; }
    if (save && !hasHeader(headers, "Save-Data")) { headers.push({ name: "Save-Data", value: "on" }); changed = true; }
    return changed ? { requestHeaders: headers } : {};
  }, { urls: ["<all_urls>"] }, ["blocking", "requestHeaders"]);

  browser.webRequest.onHeadersReceived.addListener(extendFreshness, { urls: ["<all_urls>"] }, ["blocking", "responseHeaders"]);

  function observe(d, headers, contentType, body) {
    var msg = {
      k: "obs", u: d.url, mt: d.method, t: typeMap[d.type] || "other", tab: d.tabId,
      h: headers, page: pageUrlOf(d), ct: contentType
    };
    // Pole bez wartości dotarłoby do aplikacji jako tekst „null”.
    if (body) msg.body = body;
    send(msg).catch(function () {});
  }

  function responseInfo(headers) {
    var info = { type: "", length: -1 };
    (headers || []).forEach(function (h) {
      var n = h.name.toLowerCase();
      if (n === "content-type") info.type = (h.value || "").split(";")[0].trim().toLowerCase();
      else if (n === "content-length") info.length = parseInt(h.value, 10);
    });
    return info;
  }

  function settleCapture(d) {
    var headers = pendingCaptures.get(d.requestId);
    if (!headers) return;
    pendingCaptures.delete(d.requestId);
    if (!cfg.media || d.method !== "GET" || d.statusCode < 200 || d.statusCode >= 300) return;
    var info = responseInfo(d.responseHeaders);
    var url = parse(d.url);
    if (!(url && ClintManifestReader.isManifestPath(url.pathname)) && (segmentTypes[info.type] || nonMediaTypes.test(info.type))) return;
    if (info.length >= 0 && info.length < MIN_CAPTURE_BYTES) return;
    observe(d, headers, info.type);
  }

  var playerFiles = ClintPlayerFiles.create();

  function reportPlayerFiles(d, url, headers) {
    if (d.tabId < 0) return;
    var items = playerFiles.playing(url, d.tabId, Date.now());
    if (!items) return;
    send({ k: "files", tab: d.tabId, f: headers.Referer || d.documentUrl || "", ua: headers["User-Agent"] || "", items: items }).catch(function () {});
  }

  function readOrSettle(d) {
    var headers = pendingCaptures.get(d.requestId);
    var url = headers && cfg.media ? parse(d.url) : null;
    var info = url ? responseInfo(d.responseHeaders) : null;
    if (info && ClintPlayerFiles.wants(d.type, d.statusCode, url.hostname, url.pathname, info.type, info.length)) {
      pendingCaptures.delete(d.requestId);
      try { ClintPlayerFiles.read(browser.webRequest.filterResponseData(d.requestId), playerFiles.remember); } catch (e) {}
      return {};
    }
    if (!info || segmentTypes[info.type] || !ClintManifestReader.wants(d.type, d.method, d.statusCode, url.pathname, info.type, info.length)) {
      settleCapture(d);
      return {};
    }
    try {
      var filter = browser.webRequest.filterResponseData(d.requestId);
      pendingCaptures.delete(d.requestId);
      ClintManifestReader.read(filter, function (text) {
        observe(d, headers, info.type, text);
      }, function () {
        pendingCaptures.set(d.requestId, headers);
        settleCapture(d);
      });
    } catch (e) {
      pendingCaptures.set(d.requestId, headers);
      settleCapture(d);
    }
    return {};
  }

  // Strona potrafi dopisywać token do adresów kawałków, którego nie ma w liście. Most do odtwarzacza go wtedy uzupełnia.
  var segmentQueries = new Map();
  function noteSegmentQuery(d, url) {
    if (!url.search || d.tabId < 0) return;
    var folder = d.tabId + " " + url.origin + url.pathname.slice(0, url.pathname.lastIndexOf("/") + 1);
    var known = segmentQueries.get(folder);
    var now = Date.now();
    if (known && (known.search === url.search || now - known.at < 30000)) return;
    segmentQueries.delete(folder);
    segmentQueries.set(folder, { search: url.search, at: now });
    if (segmentQueries.size > 200) segmentQueries.delete(segmentQueries.keys().next().value);
    send({ k: "segq", u: d.url, tab: d.tabId }).catch(function () {});
  }

  browser.webRequest.onSendHeaders.addListener(function (d) {
    if (!cfg.media || (d.method !== "GET" && d.method !== "POST") || !observed[d.type] || !isHttp(d.url)) return;
    var url = parse(d.url);
    if (!url || adHost(url.hostname.toLowerCase())) return;
    if (segmentPath.test(url.pathname)) {
      noteSegmentQuery(d, url);
      return;
    }
    var headers = {};
    (d.requestHeaders || []).forEach(function (h) {
      var n = h.name.toLowerCase();
      if (n !== "cookie") headers[h.name] = h.value;
    });
    reportPlayerFiles(d, url, headers);
    if (ClintPlayerFiles.isPiece(url.search)) return;
    if (d.method === "GET" && !ClintManifestReader.isManifestPath(url.pathname) && (d.type === "media" || directMediaPath.test(url.pathname))) {
      pendingCaptures.delete(d.requestId);
      observe(d, headers, "");
      return;
    }
    pendingCaptures.delete(d.requestId);
    if (pendingCaptures.size >= MAX_PENDING_CAPTURES) pendingCaptures.delete(pendingCaptures.keys().next().value);
    pendingCaptures.set(d.requestId, headers);
  }, { urls: ["<all_urls>"] }, ["requestHeaders"]);

  // Redirect hops (e.g. remote_control.php -> CDN with a token): lets the browser hand the final address to the player.
  browser.webRequest.onBeforeRedirect.addListener(function (d) {
    if (!cfg.media || d.method !== "GET" || !d.redirectUrl || !isHttp(d.url) || !isHttp(d.redirectUrl)) return;
    if (!observed[d.type]) return;
    send({ k: "redir", u: d.url, to: d.redirectUrl, tab: d.tabId, page: pageUrlOf(d) }).catch(function () {});
  }, { urls: ["<all_urls>"] });

  // Response facts for media requests (status, size, range support); they never include cookies.
  browser.webRequest.onHeadersReceived.addListener(function (d) {
    if (!cfg.media || d.method !== "GET" || !(d.type === "media" || observed[d.type]) || !isHttp(d.url)) return;
    if (d.statusCode < 200 || d.statusCode >= 300) return;
    var url = parse(d.url);
    if (!url || segmentPath.test(url.pathname)) return;
    var r = { st: d.statusCode };
    (d.responseHeaders || []).forEach(function (h) {
      var n = h.name.toLowerCase();
      if (n === "content-length") r.cl = h.value;
      else if (n === "accept-ranges") r.ar = h.value;
      else if (n === "content-type") r.ct = (h.value || "").split(";")[0].trim().toLowerCase();
      else if (n === "content-range") r.cr = h.value;
    });
    if (segmentTypes[r.ct] || nonMediaTypes.test(r.ct || "")) return;
    if (d.type !== "media" && !directMediaPath.test(url.pathname) && !/^(video|audio)\//.test(r.ct || "")) return;
    send({ k: "resp", u: d.url, tab: d.tabId, page: pageUrlOf(d), r: r }).catch(function () {});
  }, { urls: ["<all_urls>"] }, ["responseHeaders"]);

  browser.webRequest.onHeadersReceived.addListener(readOrSettle, { urls: ["<all_urls>"] }, ["blocking", "responseHeaders"]);
  browser.webRequest.onCompleted.addListener(settleCapture, { urls: ["<all_urls>"] }, ["responseHeaders"]);
  browser.webRequest.onErrorOccurred.addListener(function (d) {
    pendingCaptures.delete(d.requestId);
  }, { urls: ["<all_urls>"] });
})();
