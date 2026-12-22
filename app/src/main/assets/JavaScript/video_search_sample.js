(function (query) {
    'use strict';
    // Wyszukiwarka wideo: anonimowa kopia bieżącej strony wyników do testów wykrywania (ustawienia, „Zapisz stronę testową”).
    // Zostaje budowa strony: znaczniki, klasy, układ linków, miniatur, czasów i paginacji. Tytuły, nazwy, domeny i numery
    // filmów są zamieniane na zmyślone o tej samej długości, z losowym ziarnem, więc nie da się ich odtworzyć.
    // Skrypty, style, ramki, pola formularzy i komentarze znikają. Aplikacja dostaje HTML i czyta go zwykłym odczytem.
    var MAX_HTML = 1500000;
    var seed = 0;
    try { seed = crypto.getRandomValues(new Uint32Array(1))[0]; } catch (e) { seed = Math.floor(Math.random() * 4294967295); }

    // Słowa, po których wyszukiwarka rozpoznaje przyciski, komunikaty i okna; bez nich próbka zachowywałaby się inaczej.
    var KEEP = /(next page|następna strona|nastepna strona|load more videos|load more|show more|more results|see more|view more|more videos|pokaż więcej|pokaz wiecej|załaduj więcej|zaladuj wiecej|wczytaj więcej|więcej wyników|wiecej wynikow|więcej filmów|no results|no matches|nothing found|nothing matched|no videos found|no videos were found|brak wyników|brak wynikow|nie znaleziono|nic nie znaleziono|age verification|verify your age|weryfikacja wieku|jestem pełnoletni|i am over 18|i am 18|over 18|under 18|18 or older|18 years|are you 18|mam ukończone 18|mam 18|ukończone 18|potwierdź wiek|i agree|accept all|accept|akceptuj|zgadzam się|cookies?|consent|gdpr|rodo|zgod[aęy]|(?:^|[^\p{L}])(?:next|następna|nastepna|dalej|starsze|older|weiter|nächste|suivant|siguiente|próxima|далее|więcej|enter|yes|tak|wejdź|min|minut|m|h|s|sec|results|videos)(?![\p{L}]))/giu;
    var SEGMENTS = /^(video|videos|watch|v|embed|film|films|movie|movies|clip|clips|play|view|post|posts|p|search|szukaj|tag|tags|category|categories|channel|channels|studio|studios|network|networks|model|models|pornstar|pornstars|page|strona|en|pl|de|w|s|wp-content|wp-includes|wp-json|uploads|themes|plugins|login|signup|user|users|ajax)$/i;
    var IMAGE_WORDS = /(logo|sprite|icon|avatar|favicon|emoji|spacer|blank|pixel|badge|flag)/i;
    var SLUG_CLASS = /^((?:post_)?tag|category|cat|tags|categories|genres?|actors?|actress(?:es)?|pornstars?|models?|performers?|casts?|stars?|modelki|aktorki|channels?|studios?|networks?|author|series)[-_](?!item|list|link|name|box|wrap|thumb)(.+)$/i;
    var ATTRS = /^(class|id|role|rel|type|loading|disabled|open|colspan|aria-(label|current|disabled|modal|hidden)|title|alt|href|src|srcset|poster|itemprop|content|data-(src|original|lazy-src|thumb|thumb_url|image|lazy|echo|url|thumbnail|mediumthumb|preview|webp|poster|srcset|bg|background-image|parameters|block-id|href|page|next|action)|lazy-src)$/;
    var URL_ATTRS = /^(href|src|poster|lazy-src|data-(src|original|lazy-src|thumb|thumb_url|image|lazy|echo|url|thumbnail|mediumthumb|preview|webp|poster|bg|background-image|href))$/;
    var DROP = 'style, noscript, iframe, frame, object, embed, template, canvas, svg > *, source[type^="video"], input[type="hidden"], input[type="password"], textarea, option';

    var own = location.hostname.replace(/^www\./, '').toLowerCase();
    var siteWords = own.split('.').slice(0, -1).filter(function (w) { return w.length >= 4; });
    var og = document.querySelector('meta[property="og:site_name"]');
    if (og && clean(og.getAttribute('content')).length >= 4) siteWords.push(clean(og.getAttribute('content')).toLowerCase().replace(/\s+/g, ''));
    var hosts = {};
    var hostCount = 0;

    function clean(t) { return String(t || '').replace(/\s+/g, ' ').trim(); }

    function hash(text) {
        var h = seed ^ 2166136261;
        for (var i = 0; i < text.length; i++) h = Math.imul(h ^ text.charCodeAt(i), 16777619);
        h ^= h >>> 15; h = Math.imul(h, 2246822507); h ^= h >>> 13;
        return h >>> 0;
    }

    function word(w) {
        var h = hash(w.toLowerCase());
        var out = '';
        for (var i = 0; i < w.length; i++) {
            var set = (i + h) % 2 ? 'aeiou' : 'bcdfgklmnprst';
            var ch = set.charAt((h >>> (i % 24)) % set.length);
            out += w.charAt(i) !== w.charAt(i).toLowerCase() ? ch.toUpperCase() : ch;
            h = Math.imul(h ^ (i + 1), 16777619) >>> 0;
        }
        return out;
    }

    function digits(n) {
        // Krótkie liczby to numery stron i odcinków, długie to numery filmów.
        if (n.length <= 3) return n;
        var h = hash(n);
        return n.split('').map(function (_, i) { return i === 0 ? String(1 + h % 9) : String((h >>> (i % 20)) % 10); }).join('');
    }

    function scramble(text) { return text.replace(/\p{L}+|\d+/gu, function (w) { return /\d/.test(w) ? digits(w) : word(w); }); }

    function text(t) {
        var out = '';
        var last = 0;
        String(t || '').replace(KEEP, function (m) {
            var at = arguments[arguments.length - 2];
            out += scramble(t.slice(last, at)) + m;
            last = at + m.length;
            return m;
        });
        return out + scramble(String(t || '').slice(last));
    }

    function names(value) {
        return String(value || '').split(/\s+/).filter(Boolean).map(function (n) {
            siteWords.forEach(function (w) { n = n.replace(new RegExp(w.replace(/[^\w-]/g, '.'), 'gi'), 'site'); });
            var m = SLUG_CLASS.exec(n);
            return m ? m[1] + '-' + scramble(m[2]) : n.replace(/\d{4,}/g, digits);
        }).join(' ');
    }

    function hostFor(host) {
        host = host.toLowerCase();
        var bare = host.replace(/^www\./, '');
        if (bare === own) return host === bare ? 'example.com' : 'www.example.com';
        if (!hosts[bare]) {
            var sameSite = bare.split('.').slice(-2).join('.') === own.split('.').slice(-2).join('.');
            hosts[bare] = (sameSite ? 'cdn' + (++hostCount) + '.example.com' : 'host' + (++hostCount) + '.example.net');
        }
        return hosts[bare];
    }

    function part(p) {
        var raw = p;
        try { raw = decodeURIComponent(p); } catch (e) {}
        if (!raw || SEGMENTS.test(raw)) return p;
        var ext = /\.(jpe?g|png|webp|gif|avif|svg|php|html?|aspx?)$/i.exec(raw);
        var stem = ext ? raw.slice(0, -ext[0].length) : raw;
        var kept = IMAGE_WORDS.exec(stem);
        // Numer strony bywa sklejony ze słowem („strona-2”); reszta to nazwa filmu albo jego identyfikator.
        return encodeURIComponent((kept && ext ? kept[0].toLowerCase() + '-' : '') + scramble(stem)) + (ext ? ext[0] : '');
    }

    function url(value) {
        var v = String(value || '').trim();
        if (!v || /^(#|javascript:)/i.test(v)) return v ? v.slice(0, 1) === '#' ? '#' : 'javascript:void(0)' : v;
        if (/^data:/i.test(v)) return 'data:image/gif;base64,R0lGODlhAQABAAAAACw=';
        try {
            var u = new URL(v.replace(/&amp;/gi, '&'), location.href);
            if (u.protocol !== 'http:' && u.protocol !== 'https:') return '#';
            var path = u.pathname.split('/').map(part).join('/');
            var params = [];
            u.searchParams.forEach(function (val, key) { params.push(encodeURIComponent(key) + '=' + encodeURIComponent(scramble(val))); });
            var out = u.protocol + '//' + hostFor(u.hostname) + path + (params.length ? '?' + params.join('&') : '');
            return out;
        } catch (e) { return '#'; }
    }

    function srcset(value) {
        return String(value || '').split(',').map(function (p) {
            var bits = p.trim().split(/\s+/);
            return bits[0] ? url(bits[0]) + (bits[1] ? ' ' + bits[1] : '') : '';
        }).filter(Boolean).join(', ');
    }

    function parameters(value) {
        return String(value || '').split(';').map(function (pair) {
            var i = pair.indexOf(':');
            return i < 1 ? scramble(pair) : pair.slice(0, i) + ':' + scramble(pair.slice(i + 1));
        }).join(';');
    }

    function linked(value, key) {
        if (Array.isArray(value)) return value.map(function (v) { return linked(v, key); });
        if (value && typeof value === 'object') {
            var out = {};
            Object.keys(value).slice(0, 60).forEach(function (k) {
                if (/^(@type|@context|@graph|@id|name|url|contentUrl|embedUrl|thumbnailUrl|thumbnail|duration|uploadDate|itemListElement|item|position|mainEntity|video|hasPart)$/.test(k)) out[k] = linked(value[k], k);
            });
            return out;
        }
        if (typeof value !== 'string') return value;
        if (/^(@type|@context|duration|uploadDate)$/.test(key)) return value.slice(0, 60);
        return /^(url|contentUrl|embedUrl|thumbnailUrl|thumbnail|@id|item)$/.test(key) ? url(value) : text(value);
    }

    function attribute(el, name, value) {
        if (URL_ATTRS.test(name)) return url(value);
        if (name === 'class' || name === 'id') return names(value);
        if (name === 'srcset' || name === 'data-srcset') return srcset(value);
        if (name === 'data-parameters') return parameters(value);
        if (name === 'title' || name === 'alt' || name === 'aria-label') return text(value);
        if (name === 'content') return /^(duration)$/i.test(el.getAttribute('itemprop') || '') ? value.slice(0, 40) : /generator/i.test(el.getAttribute('name') || '') ? value.replace(/[\d.]+.*$/, '').slice(0, 40) : text(value);
        return names(value).slice(0, 80);
    }

    var root = document.documentElement;
    var copy = root.cloneNode(true);
    var from = root.getElementsByTagName('*');
    var to = Array.prototype.slice.call(copy.getElementsByTagName('*'));
    var hidden = [];
    // Style znikają, więc ukrycie i klikalność elementów zapisujemy przy nich samych.
    for (var i = 0; i < to.length; i++) {
        var css = getComputedStyle(from[i]);
        hidden[i] = css.display === 'none' ? 'display:none' : css.visibility === 'hidden' ? 'visibility:hidden' : css.pointerEvents === 'none' ? 'pointer-events:none' : '';
        if (!hidden[i] && css.cursor === 'pointer' && /^(LI|SPAN|DIV)$/.test(to[i].tagName)) hidden[i] = 'cursor:pointer';
    }
    to.forEach(function (el, n) {
        var tag = el.tagName;
        if (tag === 'SCRIPT') {
            if (/ld\+json/i.test(el.getAttribute('type') || '')) {
                try { el.textContent = JSON.stringify(linked(JSON.parse(el.textContent.replace(/[\u0000-\u001f]+/g, ' ')), '')).replace(/</g, '\\u003c'); el.removeAttribute('id'); return; } catch (e) {}
            }
            var wp = /\/wp-(content|includes)\//i.exec(el.getAttribute('src') || '');
            if (wp) { el.replaceWith(Object.assign(document.createElement('link'), { rel: 'wp', href: wp[0] + 'x.js' })); return; }
            el.remove();
            return;
        }
        if (tag === 'LINK') {
            var href = el.getAttribute('href') || '';
            var rel = el.getAttribute('rel') || '';
            var asset = /\/wp-(content|includes)\//i.exec(href);
            if (!/(^|\s)next(\s|$)/i.test(rel) && !asset) { el.remove(); return; }
            if (asset) { while (el.attributes.length) el.removeAttribute(el.attributes[0].name); el.setAttribute('rel', 'wp'); el.setAttribute('href', asset[0] + 'x.css'); return; }
        }
        if (tag === 'META' && !el.getAttribute('itemprop') && !/generator/i.test(el.getAttribute('name') || '')) { el.remove(); return; }
        var keepName = tag === 'META' ? el.getAttribute('name') : '';
        var style = el.getAttribute('style') || '';
        var bg = /background-image\s*:\s*url\(\s*['"]?([^'")]+)['"]?\s*\)/i.exec(style);
        var onclick = el.hasAttribute('onclick');
        Array.prototype.slice.call(el.attributes).forEach(function (a) {
            var name = a.name.toLowerCase();
            if (!ATTRS.test(name)) { el.removeAttribute(a.name); return; }
            el.setAttribute(a.name, attribute(el, name, a.value));
        });
        if (keepName) el.setAttribute('name', 'generator');
        if (onclick) el.setAttribute('onclick', 'return false');
        if (tag === 'INPUT') { var label = el.getAttribute('type'); if (/^(button|submit)$/i.test(label || '') && from[n].value) el.setAttribute('value', text(from[n].value)); }
        var css2 = [hidden[n], bg ? "background-image:url('" + url(bg[1]) + "')" : ''].filter(Boolean).join(';');
        if (css2) el.setAttribute('style', css2);
    });
    Array.prototype.slice.call(copy.querySelectorAll(DROP)).forEach(function (el) { el.remove(); });
    var walker = document.createTreeWalker(copy, NodeFilter.SHOW_TEXT | NodeFilter.SHOW_COMMENT);
    var nodes = [];
    while (walker.nextNode()) nodes.push(walker.currentNode);
    nodes.forEach(function (node) {
        if (node.nodeType === 8) { node.remove(); return; }
        if (node.parentNode && node.parentNode.tagName === 'SCRIPT') return;
        node.data = /\S/.test(node.data) ? text(node.data) : (node.data.indexOf('\n') >= 0 ? '\n' : ' ');
    });
    var lang = root.getAttribute('lang');
    while (copy.attributes.length) copy.removeAttribute(copy.attributes[0].name);
    if (lang) copy.setAttribute('lang', lang.slice(0, 8));
    var html = '<!DOCTYPE html>\n' + copy.outerHTML;
    if (html.length > MAX_HTML) return { ok: false, error: 'too large', length: html.length };
    var address = url(location.href);
    // Ten sam mechanizm co strony pobrane w tle: aplikacja odczyta z niego kafelki i zapisze je jako oczekiwany wynik.
    var F = window.__bgvsF = window.__bgvsF || {};
    F.sample = { s: 'done', html: html, url: address, code: 200 };
    return { ok: true, html: html, url: address };
})(window.__bgvsArg)
