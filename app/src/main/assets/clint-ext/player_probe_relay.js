// „Badaj odtwarzacz strony”: odizolowany świat rozszerzenia. Co 3 s pyta skrypt strony o liczniki, dokłada stan filmów
// i przekazuje do tła (`player_probe.js`), gdy coś się zmieniło. Adresów filmów nie czyta, tylko ich rodzaj.
(function () {
  if (globalThis.__bgPlayerProbe) return;
  globalThis.__bgPlayerProbe = true;
  var EVERY_MS = 3000;
  var last = "";
  var page = null;
  var locked = false;
  var timer = 0;
  var fetched = [];

  // Lista żądań, którą przeglądarka i tak prowadzi dla strony. Nie ma na niej żądań workera, więc widać, kto pobiera części.
  try {
    new PerformanceObserver(function (entries) {
      entries.getEntries().forEach(function (e) {
        if (/^(fetch|xmlhttprequest)$/.test(e.initiatorType) && fetched.length < 400) fetched.push(e.name.replace(/[?#].*/, ""));
      });
    }).observe({ type: "resource", buffered: true });
  } catch (e) {}

  function send(type, d, files) {
    try { return browser.runtime.sendMessage({ k: "player", t: type, d: d, fetched: files }); } catch (e) { return Promise.reject(e); }
  }

  function onPage(event) {
    try { page = JSON.parse(String(event.detail).slice(0, 60000)); } catch (e) {}
  }
  function onLocked() { locked = true; }

  function played(video) {
    var sum = 0;
    for (var i = 0; i < video.played.length; i++) sum += video.played.end(i) - video.played.start(i);
    return Math.round(sum);
  }

  function describe(video) {
    var scheme = video.srcObject ? "stream" : (/^(https?|blob|data):/.exec(video.currentSrc) || ["", ""])[1].replace("https", "http");
    return { src: scheme, played: played(video), length: isFinite(video.duration) ? Math.round(video.duration) : 0, w: video.videoWidth, h: video.videoHeight, drm: !!video.mediaKeys, error: video.error ? video.error.code : 0 };
  }

  function ask() {
    // document.open() usuwa nasłuch dokumentu, a powtórne dołączenie tej samej funkcji nic nie zmienia.
    document.addEventListener("browserg-player", onPage);
    document.addEventListener("encrypted", onLocked, true);
    page = null;
    document.dispatchEvent(new CustomEvent("browserg-player-ask"));
    var sw = false;
    try { sw = !!(navigator.serviceWorker && navigator.serviceWorker.controller); } catch (e) {}
    var d = { page: page, videos: Array.from(document.querySelectorAll("video")).slice(0, 10).map(describe), locked: locked, sw: sw };
    var text = JSON.stringify(d);
    if (text === last && !fetched.length) return;
    last = text;
    send("state", d, fetched.splice(0)).then(function (more) { if (!more) stop(); }, stop);
  }

  function stop() {
    clearInterval(timer);
    document.dispatchEvent(new CustomEvent("browserg-player-ask", { detail: "stop" }));
  }

  function begin() {
    clearInterval(timer);
    last = "";
    send("doc").then(function (more) {
      if (more) timer = setInterval(ask, EVERY_MS);
      else stop();
    }, stop);
  }

  document.addEventListener("encrypted", onLocked, true);
  // Strona przywrócona przyciskiem „Wstecz” nie uruchamia skryptów od nowa.
  window.addEventListener("pageshow", function (event) { if (event.persisted) begin(); });
  begin();
})();
