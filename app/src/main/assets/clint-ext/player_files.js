// VK (vkvideo.ru, vk.com, vk.ru): odtwarzacz strony gra z listy DASH pociętej na kawałki, której MpvG nie otworzy.
// Ta sama odpowiedź API podaje też całe pliki MP4 z dźwiękiem, więc BrowserG zapamiętuje ich adresy
// i zgłasza je, gdy strona zaczyna pobierać ten film. Filmy, których strona tylko wymienia, nie są zgłaszane.
var ClintPlayerFiles = (function () {
  "use strict";
  var MAX_BYTES = 4 * 1024 * 1024;
  var MAX_FILMS = 200;
  var REPEAT_MS = 3000;
  var apiHost = /(^|\.)(vk\.com|vk\.ru|vkvideo\.ru)$/i;
  var apiPath = /^\/(method\/(video|catalog|execute)\b|al_video\.php$)/i;
  var link = /"(mp4_(\d{3,4})|url(\d{3,4})|hls)"\s*:\s*"(https?:[^"\s]{1,4096})"/g;
  var piece = /[?&](bytes|range)=\d+-\d+(&|$)/i;

  /** Kawałek pliku wybrany w samym adresie. Osobno nie jest filmem. */
  function isPiece(search) { return piece.test(search); }

  /** Czy odpowiedź może zawierać adresy plików. */
  function wants(type, status, host, path, contentType, length) {
    return (type === "xmlhttprequest" || type === "xhr" || type === "fetch") && status === 200 && !(length > MAX_BYTES) &&
      apiHost.test(host) && apiPath.test(path) && /json|text\/(plain|html)/i.test(contentType);
  }

  function filmId(address) {
    try { return new URL(address).searchParams.get("id") || ""; } catch (e) { return ""; }
  }

  /** Pliki z odpowiedzi, po jednym na jakość, według numeru filmu, który serwer wpisuje w każdy adres. */
  function parse(text) {
    var films = {};
    var m;
    link.lastIndex = 0;
    while ((m = link.exec(text)) !== null) {
      var address = m[4].replace(/\\\//g, "/").replace(/\\u0026/gi, "&").replace(/&amp;/g, "&");
      if (address.indexOf("\\") >= 0) continue;
      var id = filmId(address);
      if (!id) continue;
      var label = (m[2] || m[3]) + "p";
      var film = films[id] || (films[id] = { files: [], hls: "" });
      if (m[1] === "hls") film.hls = address;
      else if (!film.files.some(function (f) { return f.l === label; })) film.files.push({ u: address, l: label });
    }
    return films;
  }

  function create() {
    var known = new Map();
    return {
      remember: function (text) {
        var films = parse(text);
        Object.keys(films).forEach(function (id) {
          var film = films[id];
          // Lista HLS ma te same jakości co pliki, więc jest potrzebna tylko bez nich.
          var items = film.files.length ? film.files : film.hls ? [{ u: film.hls, l: "" }] : [];
          if (!items.length) return;
          known.delete(id);
          known.set(id, { items: items, sent: {} });
          if (known.size > MAX_FILMS) known.delete(known.keys().next().value);
        });
      },
      /** Pliki filmu, który strona właśnie pobiera, albo null. Powtarzane co chwilę, bo zmiana adresu strony czyści listę. */
      playing: function (url, tab, now) {
        if (!known.size) return null;
        var film = known.get(url.searchParams.get("id") || "");
        if (!film || now - (film.sent[tab]) < REPEAT_MS) return null;
        film.sent[tab] = now;
        return film.items;
      }
    };
  }

  /** Odpowiedź idzie do strony bez zmian; found(tekst) jest wołane, zanim strona dostanie jej koniec. */
  function read(filter, found) {
    var decoder = new TextDecoder("utf-8");
    var text = "";
    var size = 0;
    filter.ondata = function (event) {
      filter.write(event.data);
      size += event.data.byteLength;
      if (size > MAX_BYTES) {
        text = "";
        filter.disconnect();
        return;
      }
      text += decoder.decode(event.data, { stream: true });
    };
    filter.onstop = function () {
      try { found(text); } finally { filter.close(); }
    };
    filter.onerror = function () { text = ""; };
  }

  return { isPiece: isPiece, wants: wants, parse: parse, create: create, read: read };
})();
if (typeof module !== "undefined") module.exports = ClintPlayerFiles;
