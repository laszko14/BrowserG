// Czyta listy filmów (HLS, DASH) z odpowiedzi, którą dostaje strona. Odpowiedź idzie do strony bez zmian,
// a wszystko, co nie wygląda na listę, jest puszczane dalej po pierwszym kawałku.
// Potrzebne przy linkach jednorazowych i żądaniach POST, bo takiej listy nie da się pobrać drugi raz.
var ClintManifestReader = (function () {
  "use strict";
  var MAX_BYTES = 2 * 1024 * 1024;
  var ENOUGH_CHARS = 1024;
  var manifestPath = /\.(m3u8|mpd)$/i;
  var manifestType = /mpegurl|dash\+xml/i;
  var mediaType = /^(video|audio)\//i;
  var codeType = /^(text\/(css|javascript|ecmascript)|application\/(json|[\w.+-]+\+json|javascript|x-javascript|ecmascript|wasm|x-protobuf|grpc)|font\/|application\/(font|x-font))/i;
  var xhrTypes = { xmlhttprequest: 1, xhr: 1, fetch: 1, other: 1 };

  function isManifestPath(path) { return manifestPath.test(path); }

  /** Czy warto zajrzeć do odpowiedzi. */
  function wants(type, method, status, path, contentType, length) {
    if (status !== 200 || (method !== "GET" && method !== "POST") || length > MAX_BYTES) return false;
    var sure = manifestType.test(contentType) || isManifestPath(path);
    if (!xhrTypes[type]) return sure && type === "media";
    return sure || !(mediaType.test(contentType) || codeType.test(contentType));
  }

  /** 1: lista, 0: jeszcze nie wiadomo, -1: coś innego. */
  function judge(text, complete) {
    var t = text.replace(/^[\uFEFF\s]+/, "");
    if (/^#EXTM3U/.test(t)) return 1;
    if (/^(<\?xml[^>]*\?>\s*)?(<!--[\s\S]*?-->\s*)*<([\w.-]+:)?MPD[\s>]/.test(t)) return 1;
    if (complete || t.length >= ENOUGH_CHARS) return -1;
    if (!t) return 0;
    return "#EXTM3U".indexOf(t.slice(0, 7)) === 0 || t.charAt(0) === "<" ? 0 : -1;
  }

  /** Dokładnie jedno wywołanie: found(tekst) albo other(). */
  function read(filter, found, other) {
    var decoder = new TextDecoder("utf-8");
    var text = "";
    var size = 0;
    var settled = false;
    function settle(call, value) {
      if (settled) return;
      settled = true;
      text = "";
      call(value);
    }
    filter.ondata = function (event) {
      filter.write(event.data);
      if (settled) return;
      size += event.data.byteLength;
      text += decoder.decode(event.data, { stream: true });
      if (size > MAX_BYTES || judge(text, false) < 0) {
        filter.disconnect();
        settle(other);
      }
    };
    filter.onstop = function () {
      filter.close();
      if (!settled && judge(text, true) > 0) settle(found, text);
      else settle(other);
    };
    filter.onerror = function () { settle(other); };
  }

  return { isManifestPath: isManifestPath, wants: wants, read: read };
})();
if (typeof module !== "undefined") module.exports = ClintManifestReader;
