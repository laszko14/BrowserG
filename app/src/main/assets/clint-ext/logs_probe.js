// Odczyt filmów na stronie do okna „Logi”. Działa w odizolowanym świecie rozszerzenia, więc strona go nie widzi.
// Nie czyta adresów ani tytułów. Ostatnia wartość pliku jest wynikiem dla tabs.executeScript.
(function () {
  var state = globalThis.__clintLogsProbe;
  if (!state) {
    state = globalThis.__clintLogsProbe = { frame: Math.random().toString(36).slice(2, 8), next: 1, videos: new WeakMap(), raf: null, rafLast: 0 };
  }

  function watch(video) {
    var known = state.videos.get(video);
    if (known) return known;
    known = { id: state.next++, waits: 0, waitedMs: 0, waitingFrom: 0 };
    state.videos.set(video, known);
    video.addEventListener("waiting", function () {
      if (video.seeking) return;
      known.waits++;
      known.waitingFrom = performance.now();
    });
    video.addEventListener("playing", function () {
      if (known.waitingFrom) known.waitedMs += performance.now() - known.waitingFrom;
      known.waitingFrom = 0;
    });
    return known;
  }

  function decoder(video) {
    if (!video.mozRequestDebugInfo) return Promise.resolve(null);
    var late = new Promise(function (resolve) { setTimeout(resolve, 700, null); });
    var read = video.mozRequestDebugInfo().then(function (info) {
      var reader = info && info.decoder && info.decoder.reader;
      return reader ? { name: String(reader.videoDecoderName || "").slice(0, 60), hardware: !!reader.videoHardwareAccelerated } : null;
    }, function () { return null; });
    return Promise.race([read, late]);
  }

  function describe(video) {
    var known = watch(video);
    var quality = video.getVideoPlaybackQuality ? video.getVideoPlaybackQuality() : null;
    var waited = known.waitedMs + (known.waitingFrom ? performance.now() - known.waitingFrom : 0);
    return decoder(video).then(function (found) {
      return {
        id: state.frame + known.id, width: video.videoWidth, height: video.videoHeight, paused: video.paused || video.ended,
        error: video.error ? video.error.code : 0, waits: known.waits, waitedMs: Math.round(waited),
        total: quality ? quality.totalVideoFrames : 0, dropped: quality ? quality.droppedVideoFrames : 0, decoder: found
      };
    });
  }

  // Zastępczy pomiar klatek, gdy silnik nie oddaje swojego.
  function frames() {
    if (!globalThis.__clintLogsRaf || window !== window.top) return null;
    if (!state.raf) {
      state.raf = [];
      (function next(now) {
        if (!globalThis.__clintLogsRaf) { state.raf = null; return; }
        if (state.rafLast && state.raf.length < 2000) state.raf.push(now - state.rafLast);
        state.rafLast = now;
        requestAnimationFrame(next);
      })(0);
    }
    return state.raf.splice(0);
  }

  var videos = Array.from(document.getElementsByTagName("video")).filter(function (video) {
    return video.error || video.readyState > 0;
  }).slice(0, 6);
  return Promise.all(videos.map(describe)).then(function (found) { return { videos: found, raf: frames() }; });
})();
