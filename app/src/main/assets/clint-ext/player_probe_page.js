// „Badaj odtwarzacz strony”: działa w świecie strony. Zapamiętuje, co strona wkłada pod adresy blob: i do odtwarzacza (MSE):
// rodzaj, rozmiar i liczbę, nigdy treść ani adres. Zawsze oddaje wynik oryginalnej funkcji i sam niczego nie wysyła, tylko odpowiada na pytanie.
(function () {
  "use strict";
  var kinds = globalThis.__browsergPlayerKinds;
  delete globalThis.__browsergPlayerKinds;
  if (!kinds) return;
  var HEAD = 1024;
  var MAX_LIST = 2 * 1024 * 1024;
  var MAX_BLOBS = 60;
  var MAX_LISTS = 12;
  var MAX_BUFFERS = 12;
  var Event = CustomEvent;
  var Bytes = Uint8Array;
  var stringify = JSON.stringify;
  var send = document.dispatchEvent.bind(document);
  var listen = document.addEventListener.bind(document);
  var slice = Blob.prototype.slice;
  var readBytes = Blob.prototype.arrayBuffer;
  var readText = Blob.prototype.text;
  var sizeOf = getter(Blob, "size");
  var typeOf = getter(Blob, "type");
  var stateOf = typeof MediaSource === "function" ? getter(MediaSource, "readyState") : null;
  var known = new WeakMap();
  var looked = 0;
  var on = true;
  var data = { sources: 0, buffers: [], blobs: {}, lists: [], keys: [], decrypt: { n: 0, bytes: 0, name: "" } };

  function getter(type, name) {
    return Object.getOwnPropertyDescriptor(type.prototype, name).get;
  }

  // Obiekt z innej ramki ma inny konstruktor, więc o rodzaju decyduje wbudowana właściwość, a nie instanceof.
  function has(read, object) {
    if (!read) return false;
    try { Reflect.apply(read, object, []); return true; } catch (e) { return false; }
  }

  function wrap(owner, name, after) {
    var real = owner && owner[name];
    if (typeof real !== "function") return;
    owner[name] = new Proxy(real, {
      apply: function (target, self, args) {
        var result = Reflect.apply(target, self, args);
        if (on) try { arm(); after(self, args, result); } catch (e) {}
        return result;
      }
    });
  }

  function count(kind) { data.blobs[kind] = (data.blobs[kind] || 0) + 1; }

  function look(blob) {
    var size = Reflect.apply(sizeOf, blob, []);
    var type = String(Reflect.apply(typeOf, blob, []));
    if (/^(image|font)\/|css/i.test(type)) return;
    if (/script/i.test(type)) return count("script");
    if (++looked > MAX_BLOBS) return count("unread");
    Reflect.apply(readBytes, Reflect.apply(slice, blob, [0, HEAD]), []).then(function (bytes) {
      var kind = kinds.kindOf(new Bytes(bytes));
      if (kind === "text" || kind === "") return count("other");
      if (kind === "?") return count(/^(video|audio)\/|mpegurl|octet/i.test(type) ? "unknown" : "other");
      count(kind);
      if ((kind !== "hls" && kind !== "dash") || size > MAX_LIST || data.lists.length >= MAX_LISTS) return;
      return Reflect.apply(readText, blob, []).then(function (text) { data.lists.push(kinds.listFacts(kind, text, false)); });
    }).catch(function () {});
  }

  wrap(URL, "createObjectURL", function (self, args) {
    if (has(stateOf, args[0])) data.sources++;
    else if (has(sizeOf, args[0])) look(args[0]);
  });

  if (stateOf) wrap(MediaSource.prototype, "addSourceBuffer", function (self, args, buffer) {
    if (data.buffers.length >= MAX_BUFFERS) return;
    var entry = { mime: String(args[0]).slice(0, 120), n: 0, bytes: 0, kinds: [], locked: false };
    known.set(buffer, entry);
    data.buffers.push(entry);
  });

  if (typeof SourceBuffer === "function") wrap(SourceBuffer.prototype, "appendBuffer", function (self, args) {
    var entry = known.get(self);
    var part = args[0];
    if (!entry || !part) return;
    entry.n++;
    entry.bytes += part.byteLength;
    if (entry.n > 4) return;
    var view = part.buffer ? new Bytes(part.buffer, part.byteOffset, Math.min(part.byteLength, 16384)) : new Bytes(part, 0, Math.min(part.byteLength, 16384));
    var kind = kinds.kindOf(view);
    if (kind && entry.kinds.indexOf(kind) < 0) entry.kinds.push(kind);
    if (kind === "mp4" && kinds.protectedMp4(view)) entry.locked = true;
  });

  wrap(Navigator.prototype, "requestMediaKeySystemAccess", function (self, args) {
    var name = String(args[0]);
    if (data.keys.length < 6 && data.keys.indexOf(name) < 0) data.keys.push(name.slice(0, 60));
  });

  // Tylko liczba i rozmiar: to jedyny pewny znak, że strona sama odszyfrowuje dane. Klucz i treść nie są czytane.
  if (typeof SubtleCrypto === "function") wrap(SubtleCrypto.prototype, "decrypt", function (self, args) {
    data.decrypt.n++;
    data.decrypt.bytes += (args[2] && args[2].byteLength) || 0;
    data.decrypt.name = String((args[0] && args[0].name) || args[0]).slice(0, 20);
  });

  function answer(event) {
    if (event.detail === "stop") on = false;
    else send(new Event("browserg-player", { detail: stringify(data) }));
  }

  // document.open() usuwa nasłuch, więc jest dopinany przy każdej okazji. Ta sama funkcja nie dołącza się dwa razy.
  function arm() { listen("browserg-player-ask", answer); }
  arm();
})();
