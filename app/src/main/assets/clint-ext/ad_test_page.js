// „Test reklam i okien”: działa w świecie strony i tylko zapisuje, który skrypt otwiera okna, pyta o zgody
// albo podpina się pod każde dotknięcie. Niczego nie blokuje i nie zmienia wyniku wywołań.
(function () {
  var TAPS = { click: 1, mousedown: 1, mouseup: 1, pointerdown: 1, pointerup: 1, touchstart: 1, touchend: 1 };
  var MAX_HOOKS = 60;
  var hooks = 0;
  var send = document.dispatchEvent.bind(document);
  var Event = CustomEvent;
  var stringify = JSON.stringify;

  function report(data) {
    try { send(new Event("browserg-ad-test", { detail: stringify(data) })); } catch (e) {}
  }

  /** Adresy skryptów z bieżącego wywołania, od najbliższego. Bez samego testu i bez powtórzeń. */
  function scripts() {
    var out = [];
    (new Error().stack || "").split("\n").forEach(function (line) {
      var at = line.lastIndexOf("@");
      var url = /^https?:\/\/[^\s]+/.exec(line.slice(at + 1));
      if (!url) return;
      url = url[0].replace(/(:\d+){1,2}$/, "");
      if (out.indexOf(url) < 0 && out.length < 6) out.push(url);
    });
    return out;
  }

  function touched() {
    return !!(navigator.userActivation && navigator.userActivation.isActive);
  }

  function absolute(url) {
    try { return url ? new URL(url, document.baseURI).href : ""; } catch (e) { return ""; }
  }

  function wrap(owner, name, before, after) {
    var real = owner && owner[name];
    if (typeof real !== "function") return;
    owner[name] = new Proxy(real, {
      apply: function (target, self, args) {
        var note = null;
        try { note = before(self, args); } catch (e) {}
        var result = Reflect.apply(target, self, args);
        if (note) {
          try { if (after) after(note, result); } catch (e) {}
          report(note);
        }
        return result;
      }
    });
  }

  wrap(window, "open", function (self, args) {
    return { t: "open", how: "window.open", at: Date.now(), url: absolute(args[0] && String(args[0])), scripts: scripts(), touch: touched() };
  }, function (note, result) { note.refused = !result; });

  function newWindowLink(el) {
    var link = el && el.closest ? el.closest("a[href], area[href]") : null;
    return link && link.target && !/^_(self|parent|top)$/i.test(link.target) ? link : null;
  }

  wrap(HTMLElement.prototype, "click", function (self) {
    var link = newWindowLink(self);
    return link && { t: "open", how: "link.click", at: Date.now(), url: link.href, scripts: scripts(), touch: touched() };
  });
  wrap(EventTarget.prototype, "dispatchEvent", function (self, args) {
    var link = args[0] && args[0].type === "click" ? newWindowLink(self) : null;
    return link && { t: "open", how: "link.click", at: Date.now(), url: link.href, scripts: scripts(), touch: touched() };
  });
  wrap(HTMLFormElement.prototype, "submit", function (self) {
    return self.target && !/^_(self|parent|top)$/i.test(self.target) ?
      { t: "open", how: "form.submit", at: Date.now(), url: absolute(self.action), scripts: scripts(), touch: touched() } : null;
  });

  // Skrypt, który słucha dotknięć całej strony, może otworzyć okno po dotknięciu czegokolwiek.
  var seen = {};
  wrap(EventTarget.prototype, "addEventListener", function (self, args) {
    if (!TAPS[args[0]] || hooks >= MAX_HOOKS) return null;
    if (self && self !== window && self !== document && self !== document.documentElement && self !== document.body) return null;
    var from = scripts();
    var key = args[0] + " " + from[0];
    if (!from.length || seen[key]) return null;
    seen[key] = true;
    hooks++;
    return { t: "hook", at: Date.now(), type: args[0], scripts: from };
  });

  ["alert", "confirm", "prompt"].forEach(function (name) {
    wrap(window, name, function () { return { t: "ask", what: name, at: Date.now(), scripts: scripts(), touch: touched() }; });
  });
  if (window.Notification) wrap(Notification, "requestPermission", function () {
    return { t: "ask", what: "notifications", at: Date.now(), scripts: scripts(), touch: touched() };
  });
})();
