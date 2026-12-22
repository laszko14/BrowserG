// Zbieranie danych silnika do okna „Logi”. Nic nie działa, dopóki aplikacja nie poprosi o zapis.
// Do aplikacji idą same liczby i kody. Karty prywatne odpadają już tutaj, poza płynnością obrazu.
var ClintLogs = (function () {
  var EVERY_MS = 2000;
  var VIDEO_TICKS = 2;
  var PROCESS_TICKS = 3;
  var SILENT_MOVES = 3;
  var SLOW_MS = 5000;
  var MAX_STARTED = 3000;
  var IDLE_GAP_MS = 1000;
  // Taka przerwa to zacięcie albo postój między ruchami palca. Z samych klatek nie da się tego rozróżnić.
  var STOP_MS = 250;
  // Te żądania z natury trwają długo.
  var longLived = { media: 1, websocket: 1, ping: 1, beacon: 1 };

  /** Opis płynności z odstępów między klatkami. Pierwszy odstęp obejmuje postój przed ruchem. */
  function frameStats(intervals, hz) {
    var all = (intervals || []).slice(1);
    var moving = all.filter(function (ms) { return ms > 0 && ms < STOP_MS; });
    var stops = all.filter(function (ms) { return ms >= STOP_MS && ms <= IDLE_GAP_MS; });
    if (moving.length < 5) return null;
    var sorted = moving.slice().sort(function (a, b) { return a - b; });
    var typical = Math.max(sorted[sorted.length >> 1], 1000 / (hz || 60));
    return {
      count: moving.length,
      late: moving.filter(function (ms) { return ms > typical * 1.8; }).length,
      typical: Math.round(typical * 10) / 10,
      longest: Math.round(sorted[sorted.length - 1]),
      stops: stops.length,
      stopped: Math.round(Math.max.apply(null, stops.concat(0))),
      pauses: all.filter(function (ms) { return ms > IDLE_GAP_MS; }).length,
      ms: Math.round(moving.reduce(function (sum, ms) { return sum + ms; }, 0))
    };
  }

  function errorKind(error) {
    var code = /^[A-Z][A-Z0-9_]{2,60}$/.test(error || "") ? error : "INNY";
    return /ABORT|CANCEL/.test(code) ? "" : code;
  }

  /** Licznik żądań z podziałem na karty. [take] oddaje tylko karty, w których coś poszło źle, i zeruje licznik. */
  function networkCounter() {
    var started = new Map();
    var tabs = new Map();
    function tab(id) {
      if (!tabs.has(id)) tabs.set(id, { tab: id, all: 0, cancelled: 0, slow: 0, slowest: 0, codes: {} });
      return tabs.get(id);
    }
    function skip(d) { return d.incognito || !/^(https?|wss?):/.test(d.url); }
    function finish(d) {
      var from = started.get(d.requestId);
      started.delete(d.requestId);
      return from === undefined ? 0 : d.timeStamp - from;
    }
    function add(entry, code, d) {
      var key = (d.type === "main_frame" ? "strona " : "") + code;
      entry.codes[key] = (entry.codes[key] || 0) + 1;
    }
    return {
      start: function (d) {
        if (skip(d)) return;
        if (started.size >= MAX_STARTED) started.delete(started.keys().next().value);
        if (!started.has(d.requestId)) started.set(d.requestId, d.timeStamp);
      },
      completed: function (d) {
        if (skip(d)) return;
        var took = finish(d);
        var entry = tab(d.tabId);
        entry.all++;
        if (d.statusCode >= 400) add(entry, d.statusCode, d);
        if (took >= SLOW_MS && !longLived[d.type]) {
          entry.slow++;
          entry.slowest = Math.max(entry.slowest, Math.round(took));
        }
      },
      failed: function (d) {
        if (skip(d)) return;
        finish(d);
        var entry = tab(d.tabId);
        entry.all++;
        // Obraz albo skrypt wzięty z pamięci zamiast z sieci to nie błąd.
        if (d.error === "NS_ERROR_PARSED_DATA_CACHED") return;
        var code = errorKind(d.error);
        if (code) add(entry, code, d);
        else entry.cancelled++;
      },
      take: function () {
        var bad = Array.from(tabs.values()).filter(function (entry) { return entry.slow || Object.keys(entry.codes).length; });
        tabs.clear();
        return bad;
      }
    };
  }

  /** Zmiany od poprzedniego odczytu filmu. Film, który stoi i niczego nie zgłosił, nie daje wpisu. */
  function videoCounter() {
    var known = new Map();
    return function (tab, video) {
      var key = tab + " " + video.id;
      var before = known.get(key) || { total: 0, dropped: 0, waits: 0, waitedMs: 0, error: 0 };
      known.delete(key);
      known.set(key, video);
      if (known.size > 200) known.delete(known.keys().next().value);
      // Strona wczytała inny film do tego samego odtwarzacza, więc liczniki ruszyły od zera.
      if (video.total < before.total) before = { total: 0, dropped: 0, waits: before.waits, waitedMs: before.waitedMs, error: 0 };
      var out = {
        tab: tab, total: video.total - before.total, dropped: Math.max(0, video.dropped - before.dropped),
        waits: video.waits - before.waits, waitedMs: Math.max(0, video.waitedMs - before.waitedMs),
        error: video.error !== before.error ? video.error : 0, width: video.width, height: video.height,
        decoder: video.decoder ? video.decoder.name : "", hardware: video.decoder ? video.decoder.hardware : null
      };
      return (out.total > 0 && !video.paused) || out.waits || out.waitedMs || out.error ? out : null;
    };
  }

  var current = null;

  function start(hz, post) {
    stop();
    var run = current = { hz: hz, ticks: 0, seen: 0, moves: 0, raf: false, busy: false, net: networkCounter(), videos: videoCounter(), engine: false, post: post };
    var filter = { urls: ["<all_urls>"] };
    browser.webRequest.onSendHeaders.addListener(run.net.start, filter);
    browser.webRequest.onCompleted.addListener(run.net.completed, filter);
    browser.webRequest.onErrorOccurred.addListener(run.net.failed, filter);
    var api = browser.clintDiagnostics;
    Promise.resolve(api ? api.start() : { failure: "brak modułu" }).then(function (res) {
      run.engine = !!api;
      if (res.failure) useRaf(run, res.failure);
    }, function () { useRaf(run, "moduł nie działa"); }).then(function () {
      if (current === run) run.timer = setInterval(tick, EVERY_MS, run);
      else if (api && !current) api.stop();
    });
  }

  function stop() {
    var run = current;
    if (!run) return;
    current = null;
    clearInterval(run.timer);
    browser.webRequest.onSendHeaders.removeListener(run.net.start);
    browser.webRequest.onCompleted.removeListener(run.net.completed);
    browser.webRequest.onErrorOccurred.removeListener(run.net.failed);
    if (run.raf) allTabs("globalThis.__clintLogsRaf = false;");
    if (browser.clintDiagnostics) browser.clintDiagnostics.stop().catch(function () {});
  }

  /** Aplikacja widzi, że strona się przewija. Jeśli silnik dalej nie oddaje klatek, jego pomiar nie działa. */
  function moved() {
    if (current) current.moves++;
  }

  function allTabs(code) {
    browser.tabs.query({}).then(function (tabs) {
      tabs.forEach(function (tab) { browser.tabs.executeScript(tab.id, { code: code }).catch(function () {}); });
    }).catch(function () {});
  }

  function useRaf(run, reason) {
    if (run.raf) return;
    run.raf = true;
    run.post({ k: "logs", note: "pomiar klatek w silniku niedostępny (" + reason + "), mierzy strona" });
  }

  async function tick(run) {
    if (run.busy || run !== current) return;
    run.busy = true;
    try {
      run.ticks++;
      var out = { k: "logs", frames: [], network: run.net.take(), videos: [], errors: [], processes: null };
      var active = null;
      if (run.engine) {
        var sample = await browser.clintDiagnostics.sample(run.ticks % PROCESS_TICKS === 1);
        (sample.windows || []).forEach(function (win) {
          run.seen += win.intervals.length;
          if (win.active) active = win;
          var stats = run.raf ? null : frameStats(win.intervals, run.hz);
          if (stats) out.frames.push(Object.assign({ tab: win.tab }, stats));
        });
        out.errors = sample.errors || [];
        out.processes = sample.processes || null;
        if (!run.seen && run.moves >= SILENT_MOVES) useRaf(run, "nie oddaje klatek");
      }
      if (!active) {
        var tab = (await browser.tabs.query({ active: true }))[0];
        if (tab) active = { tab: tab.id, hidden: tab.incognito };
      }
      if (active && !active.hidden && (run.raf || run.ticks % VIDEO_TICKS === 0)) await probe(run, active.tab, out);
      if (run !== current) return;
      if (out.frames.length || out.network.length || out.videos.length || out.errors.length || out.processes) run.post(out);
    } catch (e) {
      if (!run.failed) run.post({ k: "logs", note: "pomiar silnika przerwany: " + String((e && e.name) || "Error") });
      run.failed = true;
    } finally {
      run.busy = false;
    }
  }

  async function probe(run, tab, out) {
    var results;
    try {
      if (run.raf) await browser.tabs.executeScript(tab, { code: "globalThis.__clintLogsRaf = true;" });
      results = await browser.tabs.executeScript(tab, { file: "/logs_probe.js", allFrames: true, matchAboutBlank: true });
    } catch (e) {
      // Strony silnika (błąd, ekran startowy) nie wpuszczają skryptów.
      return;
    }
    (results || []).forEach(function (result) {
      if (!result) return;
      var stats = result.raf && frameStats(result.raf, run.hz);
      if (stats) out.frames.push(Object.assign({ tab: tab }, stats));
      result.videos.forEach(function (video) {
        var change = run.videos(tab, video);
        if (change) out.videos.push(change);
      });
    });
  }

  return { start: start, stop: stop, moved: moved, frameStats: frameStats, networkCounter: networkCounter, videoCounter: videoCounter };
})();
if (typeof module !== "undefined") module.exports = ClintLogs;
