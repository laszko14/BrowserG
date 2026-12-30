// „Badaj odtwarzacz strony” z okna „Logi”: na czas zapisu dołącza do stron skrypty `player_probe_page.js` i `player_probe_relay.js`,
// ogląda początki odpowiedzi serwera i ocenia, skąd odtwarzacz bierze film. Nic nie trafia do listy multimediów ani do Play.
// Do aplikacji idą liczby, rodzaje i oceny. Adresy służą tylko do porównań w pamięci.
var ClintPlayerProbe = (function () {
  var kinds = typeof module !== "undefined" ? require("./player_kinds.js") : globalThis.__browsergPlayerKinds;
  var EVERY_MS = 3000;
  var HEAD = 8192;
  var MAX_LOOKS = 60;
  var MAX_LISTS = 8;
  var BIG = 16 * 1024;
  var QUIET_MS = 5000;
  var MEDIA = { mp4: 1, webm: 1, ts: 1, aac: 1, mp3: 1, "image+ts": 1 };
  var FETCHED = { xmlhttprequest: 1, xhr: 1, fetch: 1, other: 1 };
  var IDS = ["browserg-player-page", "browserg-player-relay"];
  var FILTER = { urls: ["http://*/*", "https://*/*"] };
  var current = null;

  function number(v) { return typeof v === "number" && isFinite(v) && v > 0 ? Math.round(v) : 0; }
  function word(v, pattern) { return typeof v === "string" && pattern.test(v) ? v : ""; }
  function list(v, max) { return Array.isArray(v) ? v.slice(0, max) : []; }

  function cleanMime(v) {
    var m = /^\s*((?:video|audio)\/[a-z0-9.+-]{2,12})\s*(?:;\s*codecs\s*=\s*"?([\w.,\s-]{2,60})"?)?/i.exec(typeof v === "string" ? v : "");
    if (!m) return { type: "", codecs: "" };
    var codecs = (m[2] || "").split(",").map(function (c) { return c.trim(); }).filter(function (c) { return /^[a-z][\w.-]{2,24}$/i.test(c); });
    return { type: m[1].toLowerCase(), codecs: codecs.slice(0, 3).join(" + ") };
  }

  function cleanList(v, from) {
    v = v || {};
    return {
      from: from, kind: v.kind === "dash" ? "dash" : "hls", cut: v.cut === true, master: v.master === true, parts: number(v.parts), seconds: number(v.seconds),
      map: v.map === true, audio: v.audio === true, end: v.end === true, range: v.range === true, query: v.query === true, hosts: number(v.hosts), keys: number(v.keys), format: v.format === true, drm: v.drm === true, key: word(v.key, /^[A-Z0-9-]{1,20}$/),
      keyAt: word(v.keyAt, /^(http|blob|data|względny|inny)$/), at: word(v.at, /^(http|blob|data|względny|inny)$/),
      heights: list(v.heights, 12).map(number).filter(Boolean).sort(function (a, b) { return b - a; })
    };
  }

  /** Strona może podrobić zgłoszenie, więc przechodzą tylko znane pola: liczby i słowa z krótkich list. */
  function clean(d) {
    var p = (d && d.page) || {};
    var decrypt = p.decrypt || {};
    var blobs = {};
    ["hls", "dash", "mp4", "webm", "ts", "aac", "mp3", "image+ts", "unknown", "script", "unread"].forEach(function (kind) {
      var n = number((p.blobs || {})[kind]);
      if (n) blobs[kind] = n;
    });
    return {
      sources: number(p.sources),
      buffers: list(p.buffers, 12).map(function (b) {
        return Object.assign(cleanMime(b && b.mime), {
          n: number(b && b.n), bytes: number(b && b.bytes), locked: !!b && b.locked === true,
          kinds: list(b && b.kinds, 4).map(function (k) { return MEDIA[k] || k === "?" ? k : "inne"; })
        });
      }),
      blobs: blobs,
      lists: list(p.lists, MAX_LISTS).map(function (item) { return [cleanList(item, "blob")].concat(list(item && item.inner, MAX_LISTS).map(function (inner) { return cleanList(inner, "data"); })); })
        .reduce(function (all, some) { return all.concat(some); }, []).slice(0, MAX_LISTS * 2),
      keys: list(p.keys, 6).map(function (name) { return /widevine/i.test(name) ? "Widevine" : /playready/i.test(name) ? "PlayReady" : /clearkey/i.test(name) ? "ClearKey" : /fps|apple/i.test(name) ? "FairPlay" : "inny"; })
        .filter(function (name, i, all) { return all.indexOf(name) === i; }),
      decrypt: { n: number(decrypt.n), bytes: number(decrypt.bytes), name: word(decrypt.name, /^(AES-(CBC|CTR|GCM)|RSA-OAEP)$/i).toUpperCase() },
      videos: list(d && d.videos, 10).map(function (v) {
        v = v || {};
        return { src: word(v.src, /^(http|blob|data|stream)$/), played: number(v.played), length: number(v.length), w: number(v.w), h: number(v.h), drm: v.drm === true, error: number(v.error) };
      }),
      locked: !!d && d.locked === true,
      sw: !!d && d.sw === true
    };
  }

  function newNet() {
    return { n: 0, bytes: 0, kinds: {}, unread: 0, lists: [], looks: 0, unsized: 0, big: new Map(), byPage: new Set(), ranges: 0, files: new Set(), pieces: 0, media: 0, ws: 0 };
  }

  /** Ile dużych odpowiedzi widać na liście żądań samej strony. Żądań workera przeglądarka tam nie wpisuje. */
  function countFromPage(net) {
    var n = 0;
    net.big.forEach(function (times, file) { if (net.byPage.has(file)) n += times; });
    return n;
  }

  function addResponse(net, e) {
    // Bez rozmiaru od serwera znamy tylko podejrzany początek. Pełne 8 KB to na pewno nie jest drobna odpowiedź.
    var big = e.bytes >= BIG || (e.unsized && (!e.looked || e.seen >= HEAD));
    var kind = e.kind;
    if (MEDIA[kind] || (kind === "?" && big)) {
      var entry = net.kinds[kind] = net.kinds[kind] || { n: 0, bytes: 0 };
      entry.n++;
      entry.bytes += e.bytes;
      net.pieces++;
      if (e.range) net.ranges++;
      if (net.files.size < 500) net.files.add(e.file);
    } else if (!kind && big) net.unread++;
    if (MEDIA[kind] || ((kind === "?" || !kind) && big)) {
      net.n++;
      net.bytes += e.bytes;
      if (e.unsized) net.unsized++;
      if (net.big.size < 500) net.big.set(e.file, (net.big.get(e.file) || 0) + 1);
    }
  }

  /**
   * Ocena jednej ramki. grade: A–H albo "" (brak danych). enc: drm, list i page to szyfrowanie potwierdzone,
   * none: kawałki z sieci są czytelne, unknown: nie wiadomo. Sam nierozpoznany format nigdy nie znaczy szyfrowania.
   */
  function judge(state, net) {
    var appended = state.buffers.reduce(function (sum, b) { return sum + b.bytes; }, 0);
    var readable = 0;
    Object.keys(net.kinds).forEach(function (kind) { if (MEDIA[kind]) readable += net.kinds[kind].bytes; });
    var unknown = net.kinds["?"] ? net.kinds["?"].bytes : 0;
    var lists = net.lists.concat(state.lists);
    var played = state.videos.filter(function (v) { return v.played > 0; });
    var drm = state.locked || state.buffers.some(function (b) { return b.locked; }) || state.videos.some(function (v) { return v.drm; });
    var started = appended > 0 || played.length > 0;
    if (!started) return { grade: "", enc: "", appended: appended };
    var declared = lists.filter(function (l) { return l.key; });
    var listDrm = lists.some(function (l) { return l.drm || /^SAMPLE-AES/.test(l.key); });
    var enc = drm || listDrm ? "drm"
      : declared.length ? "list"
      : unknown > readable && state.decrypt.bytes >= BIG && state.decrypt.bytes >= unknown / 2 ? "page"
      : readable > 0 && readable >= unknown ? "none" : "unknown";
    function out(grade) { return { grade: grade, enc: enc, appended: appended }; }
    if (enc === "drm") return out("H");
    if (!appended) return out(played.some(function (v) { return v.src === "http"; }) ? "G" : "F");
    // Przepakowanie TS do MP4 zmienia rozmiar tylko trochę, więc dopiero połowa brakujących danych coś mówi.
    if (!(readable + unknown) || (!net.unsized && net.bytes < appended / 2)) return out("F");
    if (readable >= unknown) {
      if (net.lists.some(function (l) { return l.from === "net"; })) return out("A");
      if (state.lists.length) return out("B");
      return out(net.pieces >= 3 && net.files.size <= 2 ? "G" : "C");
    }
    return out(declared.some(function (l) { return l.key === "AES-128" && l.keyAt === "http"; }) ? "D" : "E");
  }

  function describe(frame) {
    var state = frame.state, net = frame.net;
    var result = judge(state, net);
    var best = state.videos.slice().sort(function (a, b) { return b.played - a.played || b.length - a.length; })[0] || null;
    return {
      frame: frame.id !== 0, grade: result.grade, enc: result.enc, appended: result.appended,
      sources: state.sources, buffers: state.buffers, blobs: state.blobs, lists: net.lists.concat(state.lists).slice(0, MAX_LISTS * 2),
      keys: state.keys, decrypt: state.decrypt, video: best, sw: state.sw,
      net: { n: net.n, bytes: net.bytes, kinds: net.kinds, unread: net.unread, unsized: net.unsized, fromPage: countFromPage(net), ranges: net.ranges, files: net.files.size, media: net.media, ws: net.ws }
    };
  }

  function hasSigns(f) {
    return !!(f.grade || f.sources || f.buffers.length || f.lists.length || Object.keys(f.blobs).some(function (k) { return k !== "script" && k !== "unread"; }));
  }

  function createRun(post) {
    var tabs = new Map();
    var pending = new Map();
    var loads = 0;
    var outside = { n: 0, bytes: 0 };
    var run = { post: post, tabs: tabs };

    function tabOf(id) {
      if (!tabs.has(id)) tabs.set(id, { id: id, load: ++loads, frames: new Map(), errors: {}, at: Date.now(), dirty: false, ready: false });
      return tabs.get(id);
    }
    function frameOf(tab, id) {
      if (!tab.frames.has(id)) tab.frames.set(id, { id: id, net: newNet(), state: clean(null) });
      return tab.frames.get(id);
    }
    function report(tab, final) {
      tab.dirty = false;
      var frames = Array.from(tab.frames.values()).map(describe);
      return {
        tab: tab.id, load: tab.load, final: final, ready: tab.ready, errors: tab.errors, outside: outside.n,
        player: frames.some(function (f) { return f.video; }),
        quiet: Date.now() - tab.at < QUIET_MS && !Object.keys(tab.errors).length,
        frames: frames.filter(hasSigns)
      };
    }
    run.closed = function (id) {
      var tab = tabs.get(id);
      tabs.delete(id);
      if (tab && tab.ready) post({ k: "logs", players: [report(tab, true)] });
    };
    run.flush = function () {
      var changed = Array.from(tabs.values()).filter(function (tab) { return tab.dirty && tab.ready; });
      if (changed.length) post({ k: "logs", players: changed.map(function (tab) { return report(tab, false); }) });
    };
    run.message = function (msg, sender) {
      var id = sender.tab.id;
      if (msg.t === "doc") {
        // Nowy dokument w głównej ramce to nowa strona.
        if (!sender.frameId) run.closed(id);
        var tab = tabOf(id);
        tab.frames.delete(sender.frameId);
        if (!sender.frameId) tab.ready = true;
        tab.dirty = true;
      } else {
        var frame = frameOf(tabOf(id), sender.frameId);
        var fresh = clean(msg.d);
        // Te adresy zostają w tle rozszerzenia i służą tylko do porównania.
        list(msg.fetched, 400).forEach(function (file) { if (typeof file === "string" && frame.net.byPage.size < 3000) frame.net.byPage.add(file); });
        // Drobne żądania strony mogły zużyć limit podglądu, zanim film ruszył.
        if (!frame.state.buffers.length && fresh.buffers.length) frame.net.looks = 0;
        frame.state = fresh;
        tabOf(id).dirty = true;
      }
    };

    function finish(e) {
      if (!e.completed || e.looking || e.counted) return;
      e.counted = true;
      if (!e.bytes) { e.bytes = e.seen; e.unsized = true; }
      addResponse(e.net, e);
      e.tab.dirty = true;
    }

    /** Pierwsze 8 KB odpowiedzi. Każdy fragment najpierw idzie do strony, a reszta płynie już poza rozszerzeniem. */
    function look(d, e) {
      var filter = browser.webRequest.filterResponseData(d.requestId);
      var parts = [];
      e.looking = true;
      function done() {
        if (!e.looking) return;
        e.looking = false;
        try {
          var bytes = new Uint8Array(e.seen), at = 0;
          parts.forEach(function (part) { bytes.set(part, at); at += part.length; });
          parts = [];
          e.kind = kinds.kindOf(bytes);
          if (e.net.lists.length < MAX_LISTS && /^(hls|dash|text\+hls)$/.test(e.kind)) {
            var text = new TextDecoder("utf-8").decode(bytes);
            if (e.kind === "text+hls") text = text.slice(text.indexOf("#EXTM3U")).replace(/\\[rn]/g, "\n").replace(/\\(.)/g, "$1");
            e.net.lists.push(cleanList(kinds.listFacts(e.kind === "dash" ? "dash" : "hls", text, e.seen >= HEAD), e.kind === "text+hls" ? "text" : "net"));
          }
        } catch (err) {}
        finish(e);
      }
      filter.ondata = function (event) {
        filter.write(event.data);
        if (!e.looking) return;
        var part = new Uint8Array(event.data).slice(0, HEAD - e.seen);
        parts.push(part);
        e.seen += part.length;
        if (e.seen >= HEAD) { filter.disconnect(); done(); }
      };
      filter.onstop = function () { filter.close(); done(); };
      filter.onerror = done;
    }

    run.headers = function (d) {
      try {
        if (d.incognito || (d.originUrl || "").indexOf("moz-extension:") === 0) return;
        var length = 0;
        (d.responseHeaders || []).forEach(function (h) { if (h.name.toLowerCase() === "content-length") length = number(Number(h.value)); });
        if (d.tabId < 0) {
          if (FETCHED[d.type] && length >= BIG) { outside.n++; outside.bytes += length; }
          return;
        }
        if (d.type === "main_frame") return;
        var tab = tabOf(d.tabId);
        if (d.statusCode >= 400) {
          if (FETCHED[d.type] || d.type === "media" || d.type === "sub_frame") { tab.errors[d.statusCode] = (tab.errors[d.statusCode] || 0) + 1; tab.dirty = true; }
          return;
        }
        if (d.statusCode !== 200 && d.statusCode !== 206) return;
        var net = frameOf(tab, d.frameId).net;
        // Zwykły plik gra odtwarzacz przeglądarki. Tego żądania nie dotykamy.
        if (d.type === "media") { net.media++; tab.dirty = true; return; }
        if (!FETCHED[d.type]) return;
        var e = { tab: tab, net: net, kind: "", bytes: length, seen: 0, range: d.statusCode === 206, file: d.url.replace(/[?#].*/, ""), looking: false, looked: false, completed: false, unsized: false };
        if (pending.size >= 500) pending.delete(pending.keys().next().value);
        pending.set(d.requestId, e);
        if (net.looks < MAX_LOOKS) { net.looks++; e.looked = true; look(d, e); }
      } catch (err) {}
    };
    run.completed = function (d) {
      var e = pending.get(d.requestId);
      if (!e) return;
      pending.delete(d.requestId);
      e.completed = true;
      if (!e.bytes) e.bytes = number(d.responseSize);
      finish(e);
    };
    run.failed = function (d) { pending.delete(d.requestId); };
    run.socket = function (d) {
      if (d.type !== "websocket" || d.tabId < 0 || d.incognito) return;
      var tab = tabOf(d.tabId);
      frameOf(tab, d.frameId).net.ws++;
      tab.dirty = true;
    };
    return run;
  }

  function unregister() { return browser.scripting.unregisterContentScripts({ ids: IDS }).catch(function () {}); }

  function start(post) {
    stop();
    var run = current = createRun(post);
    browser.webRequest.onHeadersReceived.addListener(run.headers, FILTER, ["blocking", "responseHeaders"]);
    browser.webRequest.onCompleted.addListener(run.completed, FILTER);
    browser.webRequest.onErrorOccurred.addListener(run.failed, FILTER);
    browser.webRequest.onBeforeRequest.addListener(run.socket, { urls: ["ws://*/*", "wss://*/*"] });
    browser.tabs.onRemoved.addListener(run.closed);
    run.timer = setInterval(run.flush, EVERY_MS);
    unregister().then(function () {
      if (current !== run) return;
      var where = { matches: ["<all_urls>"], runAt: "document_start", allFrames: true, matchOriginAsFallback: true, persistAcrossSessions: false };
      return browser.scripting.registerContentScripts([
        Object.assign({ id: IDS[0], js: ["player_kinds.js", "player_probe_page.js"], world: "MAIN" }, where),
        Object.assign({ id: IDS[1], js: ["player_probe_relay.js"] }, where)
      ]);
    }).then(function () {
      if (current === run) post({ k: "logs", playersOn: true });
      else if (!current) unregister();
    }, function (e) {
      if (current === run) post({ k: "logs", note: "badanie odtwarzacza nie działa: " + String((e && e.name) || "Error") });
    });
  }

  function stop() {
    var run = current;
    if (!run) return;
    current = null;
    clearInterval(run.timer);
    browser.webRequest.onHeadersReceived.removeListener(run.headers);
    browser.webRequest.onCompleted.removeListener(run.completed);
    browser.webRequest.onErrorOccurred.removeListener(run.failed);
    browser.webRequest.onBeforeRequest.removeListener(run.socket);
    browser.tabs.onRemoved.removeListener(run.closed);
    unregister();
  }

  if (typeof browser !== "undefined") {
    browser.runtime.onMessage.addListener(function (msg, sender) {
      if (!msg || msg.k !== "player") return;
      if (!current || !sender.tab || sender.tab.incognito) return Promise.resolve(false);
      current.message(msg, sender);
      return Promise.resolve(true);
    });
  }

  return { start: start, stop: stop, clean: clean, judge: judge, newNet: newNet, addResponse: addResponse };
})();
if (typeof module !== "undefined") module.exports = ClintPlayerProbe;
