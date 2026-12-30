// „Badaj odtwarzacz strony”: rozpoznaje dane po pierwszych bajtach i opisuje listę HLS lub DASH samymi liczbami.
// Wspólne dla tła i świata strony. Na stronie `player_probe_page.js` od razu usuwa tę nazwę, więc strona jej nie widzi.
globalThis.__browsergPlayerKinds = (function () {
  "use strict";
  var BOXES = { ftyp: 1, styp: 1, moof: 1, moov: 1, sidx: 1, emsg: 1, prft: 1 };

  function latin(u, from, to) {
    var out = "";
    for (var i = from; i < Math.min(u.length, to); i++) out += String.fromCharCode(u[i]);
    return out;
  }

  /** Kawałek TS ma bajt 0x47 co 188 bajtów. Jeden taki bajt to za mało, żeby coś stwierdzić. */
  function tsAt(u, i) { return u[i] === 0x47 && u[i + 188] === 0x47 && u[i + 376] === 0x47; }

  function isImage(u, head) {
    return head.slice(1, 4) === "PNG" || (u[0] === 0xFF && u[1] === 0xD8 && u[2] === 0xFF) || /^GIF8/.test(head) || (/^RIFF/.test(head) && head.slice(8, 12) === "WEBP");
  }

  /** hls, dash, mp4, webm, ts, aac, mp3, text, text+hls, image, image+ts albo „?”, gdy początek nic nie mówi. */
  function kindOf(u) {
    if (!u.length) return "";
    var head = latin(u, 0, 600);
    var text = head.replace(/^(\xEF\xBB\xBF|\s)+/, "");
    if (/^#EXTM3U/.test(text)) return "hls";
    if (/^(<\?xml[^>]*\?>\s*)?(<!--[\s\S]*?-->\s*)*<([\w.-]+:)?MPD[\s>]/.test(text)) return "dash";
    if (BOXES[head.slice(4, 8)]) return "mp4";
    if (u[0] === 0x1A && u[1] === 0x45 && u[2] === 0xDF && u[3] === 0xA3) return "webm";
    if (u[0] === 0x1F && u[1] === 0x43 && u[2] === 0xB6 && u[3] === 0x75) return "webm";
    if (tsAt(u, 0)) return "ts";
    if (isImage(u, head)) {
      for (var i = 8; i + 376 < u.length; i++) if (tsAt(u, i)) return "image+ts";
      return "image";
    }
    if (/^ID3/.test(head)) return "mp3";
    if (u[0] === 0xFF && (u[1] & 0xF6) === 0xF0) return "aac";
    if (/^[\x09\x0A\x0D\x20-\x7E\x80-\xFF]{8,}$/.test(head.slice(0, 200)) && printable(u) > 0.9) return latin(u, 0, u.length).indexOf("#EXTM3U") >= 0 ? "text+hls" : "text";
    return "?";
  }

  function printable(u) {
    var n = Math.min(u.length, 400), good = 0;
    for (var i = 0; i < n; i++) if (u[i] === 9 || u[i] === 10 || u[i] === 13 || (u[i] > 31 && u[i] < 127)) good++;
    return good / n;
  }

  /** Nagłówek MP4 sam mówi, że ścieżka jest zaszyfrowana (typ próbki encv lub enca). */
  function protectedMp4(u) {
    return /enc[va][\s\S]{0,4000}sinf/.test(latin(u, 0, Math.min(u.length, 16384)));
  }

  /** [alone]: lista wpisana jako data: nie ma własnego adresu, więc względne odwołania prowadzą donikąd. */
  function schemeOf(address, alone) {
    var m = /^([a-z][a-z0-9+.-]*):/i.exec(address || "");
    if (!m) return !address ? "" : alone ? "względny" : "http";
    var s = m[1].toLowerCase();
    return s === "https" ? "http" : s === "http" || s === "blob" || s === "data" ? s : "inny";
  }

  /** Treść listy wpisanej w adres data: albo "". */
  function dataText(address) {
    var m = /^data:([^,]*),([\s\S]*)$/i.exec(address);
    if (!m || m[2].length > 4 * 1024 * 1024) return "";
    try { return /;\s*base64\s*$/i.test(m[1]) ? atob(decodeURIComponent(m[2]).replace(/\s+/g, "")) : decodeURIComponent(m[2]); } catch (e) { return ""; }
  }

  /** Opis listy bez adresów. [cut]: znamy tylko początek, więc liczba części jest niepełna. [alone]: lista z adresu data:. */
  function listFacts(kind, text, cut, alone) {
    if (kind === "dash") return { kind: "dash", cut: !!cut, drm: /ContentProtection/.test(text), heights: heightsOf(text, /\bheight="(\d{2,5})"/g) };
    var out = { kind: "hls", cut: !!cut, master: /#EXT-X-STREAM-INF/.test(text), parts: 0, seconds: 0, map: /#EXT-X-MAP/.test(text), audio: /#EXT-X-MEDIA:[^\n]*TYPE=AUDIO/.test(text),
      end: /#EXT-X-ENDLIST/.test(text), range: /#EXT-X-BYTERANGE/.test(text), query: false, hosts: 0, keys: 0, format: false, key: "", keyAt: "", at: "",
      heights: heightsOf(text, /RESOLUTION=\d+x(\d{2,5})/g), inner: [] };
    var hosts = {}, keys = {};
    function innerList(address) {
      if (alone || out.inner.length >= 8 || !/^data:/i.test(address)) return;
      var content = dataText(address);
      if (/^\s*#EXTM3U/.test(content)) out.inner.push(listFacts("hls", content, false, true));
    }
    text.split(/\r?\n/).forEach(function (line) {
      line = line.trim();
      if (/^#EXTINF:/.test(line)) { out.parts++; out.seconds += parseFloat(line.slice(8)) || 0; }
      else if (/^#EXT-X-(SESSION-)?KEY:/.test(line)) {
        var method = /METHOD=([A-Z0-9-]+)/.exec(line);
        if (method && method[1] !== "NONE") {
          var address = (/URI="([^"]*)"/.exec(line) || [])[1];
          out.key = method[1];
          out.keyAt = schemeOf(address, alone);
          if (/KEYFORMAT="(?!identity")/.test(line)) out.format = true;
          keys[address] = 1;
        }
      } else if (/^#EXT-X-MEDIA:/.test(line)) innerList((/URI="([^"]*)"/.exec(line) || [])[1] || "");
      else if (line && line[0] !== "#") {
        if (!out.at) out.at = schemeOf(line, alone);
        innerList(line);
        var link = /^https?:\/\/([^\/?#]+)[^?#]*(\?)?/i.exec(line);
        if (link) { hosts[link[1]] = 1; if (link[2]) out.query = true; }
      }
    });
    out.seconds = Math.round(out.seconds);
    out.hosts = Object.keys(hosts).length;
    out.keys = Object.keys(keys).length;
    return out;
  }

  function heightsOf(text, pattern) {
    var out = [], m;
    while ((m = pattern.exec(text)) && out.length < 12) if (out.indexOf(+m[1]) < 0) out.push(+m[1]);
    return out;
  }

  return { kindOf: kindOf, protectedMp4: protectedMp4, listFacts: listFacts };
})();
if (typeof module !== "undefined") module.exports = globalThis.__browsergPlayerKinds;
