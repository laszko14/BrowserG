// Ambient z MpvG (rex_ambient_plus.lua, EXTEND): kolory z krawędzi filmu wypełniają czarne pasy i miękną w stronę brzegu ekranu.
// Rysuje tylko na pasach, sam film zostaje bez zmian. Niczego nie zapisuje ani nie wysyła.
(function () {
  if (window.__clintAmbient) return;
  var ACROSS = 24, SMALL = 96, SOFT = 4;
  var MIN_GAP = 66, MAX_GAP = 1000, MAX_LOAD = 0.08;

  function smooth(x) {
    x = Math.max(0, Math.min(1, x));
    return x * x * (3 - 2 * x);
  }

  // Pasy przy obrazie w polu w x h. Tylko przy jednej parze boków; [x, y, szerokość, wysokość, bok].
  function bars(w, h, ratio, frame, dpr) {
    var iw = Math.min(w, h * frame), ih = Math.min(h, w / frame);
    if (!(ratio > 0) || !(iw > 0) || !(ih > 0)) return [];
    // Zaokrąglenie w stronę filmu, żeby na styku nie została ciemna linia.
    var side = Math.ceil((w - iw) / 2 * dpr) / dpr, top = Math.ceil((h - ih) / 2 * dpr) / dpr;
    if (side >= 2 && top < 2) return [[0, 0, side, h, "l"], [w - side, 0, side, h, "r"]];
    if (top >= 2 && side < 2) return [[0, 0, w, top, "t"], [0, h - top, w, top, "b"]];
    return [];
  }

  function start(video, fit) {
    var root = document.createElement("div");
    if (!root.showPopover || !video.videoWidth) return null;
    var small = document.createElement("canvas"), soft = document.createElement("canvas");
    var sg = small.getContext("2d"), fg = soft.getContext("2d");
    var sides = [], key = "", gap = MIN_GAP, lastAt = -1e9, frameId = 0, timer = 0, stopped = false;
    if (!sg || !fg) return null;

    root.setAttribute("popover", "manual");
    root.setAttribute("data-clint-ambient", "");
    root.style.cssText = "all:initial!important;position:fixed!important;inset:0!important;width:100%!important;height:100%!important;margin:0!important;padding:0!important;border:0!important;background:transparent!important;overflow:hidden!important;pointer-events:none!important;visibility:visible!important";

    // Pełny ekran zakrywa resztę strony, więc pasy muszą leżeć w tej samej, najwyższej warstwie.
    function show() {
      try {
        if (!root.isConnected) (document.body || document.documentElement).appendChild(root);
        if (!root.matches(":popover-open")) root.showPopover();
        return true;
      } catch (e) { return false; }
    }

    function layout() {
      var r = video.getBoundingClientRect(), dpr = window.devicePixelRatio || 1;
      var ratio = video.videoWidth / video.videoHeight, mode = fit();
      var frame = mode === "r169" ? 16 / 9 : mode === "r43" ? 4 / 3 : ratio;
      var list = mode === "fit" || mode === "r169" || mode === "r43" ? bars(r.width, r.height, ratio, frame, dpr) : [];
      var next = [r.left, r.top, ratio, dpr].concat(list).join();
      if (next === key) return false;
      key = next;
      root.textContent = "";
      small.width = SMALL;
      small.height = Math.max(24, Math.min(160, Math.round(SMALL / ratio)));
      sides = list.map(function (b) {
        var c = document.createElement("canvas"), across = b[4] === "l" || b[4] === "r";
        c.width = across ? ACROSS : small.width;
        c.height = across ? small.height : ACROSS;
        c.style.cssText = "all:initial!important;position:absolute!important;pointer-events:none!important;visibility:visible!important;left:" + (r.left + b[0]) + "px!important;top:" + (r.top + b[1]) + "px!important;width:" + b[2] + "px!important;height:" + b[3] + "px!important";
        root.appendChild(c);
        // Rozmycie kończy narastać po 55% pasa, najdalej 96 px od filmu.
        var size = across ? b[2] : b[3];
        return { side: b[4], g: c.getContext("2d"), reach: Math.max(24, Math.min(96, size * 0.55)) / size };
      });
      return true;
    }

    // Jeden pas: przy filmie kolor samej krawędzi, dalej coraz bardziej rozmyty wzdłuż brzegu.
    function paint(s, alpha) {
      var g = s.g, w = small.width, h = small.height, across = s.side === "l" || s.side === "r";
      var last = s.side === "r" || s.side === "b";
      g.imageSmoothingEnabled = true;
      g.imageSmoothingQuality = "high";
      for (var i = 0; i < ACROSS; i++) {
        var at = last ? i : ACROSS - 1 - i, k = smooth((i + 0.5) / ACROSS / s.reach);
        g.globalAlpha = alpha;
        if (across) g.drawImage(small, last ? w - 1 : 0, 0, 1, h, at, 0, 1, h);
        else g.drawImage(small, 0, last ? h - 1 : 0, w, 1, 0, at, w, 1);
        g.globalAlpha = alpha * k;
        if (across) g.drawImage(soft, last ? soft.width - 1 : 0, 0, 1, soft.height, at, 0, 1, h);
        else g.drawImage(soft, 0, last ? soft.height - 1 : 0, soft.width, 1, 0, at, w, 1);
      }
    }

    function draw(whole) {
      if (stopped || video.readyState < 2 || !video.videoWidth) return;
      if (layout()) whole = true;
      if (!sides.length || !show()) return;
      var t = performance.now();
      try {
        sg.imageSmoothingQuality = "high";
        sg.drawImage(video, 0, 0, small.width, small.height);
        soft.width = Math.max(4, Math.round(small.width / SOFT / 2));
        soft.height = Math.max(4, Math.round(small.height / SOFT / 2));
        fg.imageSmoothingQuality = "high";
        fg.drawImage(small, 0, 0, soft.width, soft.height);
        // Płynne przejście między klatkami; po przewinięciu od razu nowy obraz.
        var alpha = whole ? 1 : Math.min(1, gap / 250);
        sides.forEach(function (s) { paint(s, alpha); });
      } catch (e) { stop(); return; }
      // Na wolnym telefonie odświeżanie rzednie, żeby film się nie zacinał.
      var cost = performance.now() - t;
      gap = Math.max(MIN_GAP, Math.min(MAX_GAP, (gap + cost / MAX_LOAD) / 2));
    }

    function tick() {
      if (stopped) return;
      var now = performance.now();
      if (now - lastAt >= gap) { lastAt = now; draw(false); }
    }

    function loop() {
      if (stopped) return;
      frameId = video.requestVideoFrameCallback(function () { tick(); loop(); });
    }

    function whole() { draw(true); }

    function stop() {
      if (stopped) return;
      stopped = true;
      clearInterval(timer);
      if (frameId) try { video.cancelVideoFrameCallback(frameId); } catch (e) {}
      window.removeEventListener("resize", whole);
      video.removeEventListener("seeked", whole);
      video.removeEventListener("resize", whole);
      document.removeEventListener("fullscreenchange", whole, true);
      root.remove();
    }

    window.addEventListener("resize", whole);
    video.addEventListener("seeked", whole);
    video.addEventListener("resize", whole);
    // Wejście na pełny ekran zamyka warstwę z pasami, więc trzeba ją pokazać ponownie.
    document.addEventListener("fullscreenchange", whole, true);
    if (video.requestVideoFrameCallback) loop();
    else timer = setInterval(function () { if (!video.paused && !document.hidden) tick(); }, MIN_GAP);
    whole();
    return { stop: stop, redraw: whole };
  }

  window.__clintAmbient = { start: start, bars: bars };
})();
