(function (arg) {
    'use strict';
    // „Dokładny test strony”: opis budowy otwartej strony do logu, bez jej treści. Aplikacja ustawia window.__bgvsProbe przed wykonaniem:
    // 'map' (grupy linków, dane strony, spisy) albo 'where:nazwa' (gdzie na stronie jest ta nazwa).
    // Muszą odpowiadać listom w VideoSearchSections.kt.
    var PERSON = /^(actors?|actress(es)?|pornstars?|models?|performers?|casts?|stars?|modelki|modelka|aktorki|aktorka|aktorzy|gwiazdy)$/i;
    var TAG = /^(tags?|tagi)$/i;
    var CATEGORY = /^(categor(y|ies)|genres?|kategori[ae]|gatunki)$/i;
    var STUDIO = /^(studios?|studia|wytw[oó]rni[ae]|productions?|producers?|labels?|networks?|paysites?|brands?)$/i;
    var CHANNEL = /^(channels?|kana[lł]y|sites?)$/i;
    var MAX_GROUPS = 25;
    var MAX_PLACES = 12;

    function clean(t) { return String(t || '').replace(/\s+/g, ' ').trim(); }

    function plain(t) {
        return String(t || '').toLowerCase().replace(/ł/g, 'l').replace(/đ/g, 'd').replace(/ø/g, 'o').replace(/ß/g, 'ss')
            .normalize('NFD').replace(/\p{Mn}+/gu, '').replace(/[^\p{L}\p{N}]+/gu, ' ').trim();
    }

    function link(a) {
        try {
            var u = new URL(String(a.getAttribute('href') || '').trim(), location.href);
            return u.protocol === 'http:' || u.protocol === 'https:' ? u : null;
        } catch (e) { return null; }
    }

    function mine(u) { return u.hostname.replace(/^www\./, '') === location.hostname.replace(/^www\./, ''); }

    function parts(u) { return u.pathname.split('/').filter(Boolean).map(function (p) { try { return decodeURIComponent(p); } catch (e) { return p; } }); }

    function kindOf(p) {
        for (var i = 0; i + 1 < p.length; i++) {
            if (PERSON.test(p[i])) return 'P';
            if (TAG.test(p[i])) return 'T';
            if (CATEGORY.test(p[i])) return 'G';
            if (STUDIO.test(p[i])) return 'S';
            if (CHANNEL.test(p[i])) return 'C';
        }
        return '-';
    }

    function linkText(a) {
        var img = a.querySelector('img[alt]');
        return clean(a.textContent) || clean(a.getAttribute('title')) || (img ? clean(img.getAttribute('alt')) : '');
    }

    /** Ile razy każda część adresu powtarza się na stronie: tylko powtarzające się słowa należą do budowy strony, a nie do treści. */
    var common = {};
    var all = [];
    (function () {
        var as = document.querySelectorAll('a[href]');
        for (var i = 0; i < as.length && i < 6000; i++) {
            var u = link(as[i]);
            if (!u) continue;
            var p = parts(u);
            all.push({ a: as[i], u: u, p: p });
            if (mine(u)) p.slice(0, -1).forEach(function (s, n) { var k = n + '/' + s; common[k] = (common[k] || 0) + 1; });
        }
    })();

    /** Kształt adresu: `{name}` tam, gdzie jest tekst linku, `N` za liczby, a treść jako `slug(długość)`. */
    function frame(p, u, text) {
        var name = plain(text).split(' ').filter(Boolean);
        var out = p.map(function (s, i) {
            var ext = (s.match(/\.(html?|php|aspx?)$/i) || [''])[0];
            var stem = s.slice(0, s.length - ext.length);
            var words = plain(stem).split(' ').filter(Boolean);
            if (/^\d+$/.test(stem)) return 'N' + ext;
            var joined = name.join('');
            if (name.length && name.length <= 5) {
                if (words.join('') === joined) return '{name' + (/_/.test(stem) ? '_' : /[+ ]/.test(stem) ? '+' : words.length > 1 ? '-' : '') + '}' + ext;
                if (joined.length > 3 && words.join('').indexOf(joined) === 0) return '{name}+' + (/^\d+$/.test(words.join('').slice(joined.length)) ? 'N' : 'slug') + ext;
                if (joined.length > 3 && words.join('').slice(-joined.length) === joined) return (/^\d/.test(stem) ? 'N' : 'slug') + '+{name}' + ext;
            }
            if (i < p.length - 1 && (common[i + '/' + s] || 0) >= 2 && stem.length <= 30 && !/\d{3}/.test(stem)) return stem;
            if (kindOf([s, '']) !== '-') return stem + ext;
            return (words.length > 1 ? 'slug' : 'id') + '(' + stem.length + ')' + ext;
        });
        var keys = [];
        u.searchParams.forEach(function (v, k) { if (keys.length < 4) keys.push(k.slice(0, 16) + '=' + (/^\d+$/.test(v) ? 'N' : name.length && plain(v).replace(/ /g, '') === name.join('') ? '{name}' : 'x')); });
        return '/' + out.join('/') + (p.length && /\/$/.test(u.pathname) ? '/' : '') + (keys.length ? '?' + keys.join('&') : '');
    }

    /** Prosty opis elementu: znacznik i najwyżej dwie klasy, bez klas wpisów WordPressa, w których są nazwy. */
    function one(el) {
        var cls = String(el.getAttribute('class') || '').split(/\s+/).filter(function (c) {
            return c && c.length <= 28 && !/\d{3}/.test(c) && !/^(actors?|actress(es)?|pornstars?|models?|performers?|tags?|category|categories|genre|studios?)-/i.test(c);
        });
        return el.tagName.toLowerCase() + cls.slice(0, 2).map(function (c) { return '.' + c; }).join('');
    }

    function path(el) {
        var out = [];
        for (var e = el, d = 0; e && d < 3 && e !== document.body && e !== document.documentElement; e = e.parentElement, d++) out.unshift(one(e));
        return out.join('>') || (el ? el.tagName.toLowerCase() : '');
    }

    /** Podpis wiersza, np. „Tagi:”: krótki tekst przed elementem. */
    function label(el) {
        for (var e = el, d = 0; e && d < 4 && e !== document.body; e = e.parentElement, d++) {
            for (var s = e.previousSibling, n = 0; s && n < 6; s = s.previousSibling, n++) {
                if (s.nodeType !== 1 && s.nodeType !== 3) continue;
                if (s.nodeType === 1 && (s.tagName === 'A' || s.querySelector('a, img, script, style'))) continue;
                var t = clean(s.textContent);
                if (t.length < 2) continue;
                // Bez dwukropka tylko jedno słowo: dłuższy nagłówek bywa tytułem albo nazwiskiem.
                if (t.length <= 24 && (/:$/.test(t) || (/^(H\d|B|STRONG|DT|TH|LABEL)$/.test(s.tagName || '') && t.indexOf(' ') < 0))) return t;
                break;
            }
        }
        return '';
    }

    function inMenu(el) { return !!el.closest('nav, header, footer, [role="navigation"]'); }

    // Zapis dat: tylko te słowa trafiają do logu, reszta liter to „x”, a każda cyfra to „9”.
    var DATE_WORDS = /^(ago|temu|today|yesterday|dzisiaj|wczoraj|added|uploaded|published|posted|submitted|released|dodano|opublikowano|date|data|on|an?|one|s|secs?|seconds?|mins?|minutes?|h|hrs?|hours?|days?|d|w|wks?|weeks?|mos?|months?|y|yrs?|years?|dni|dzień|tydz|tygodni[ae]?|mies|miesi[ąę]c[aeęy]*|rok|lata?|t|z)$/i;
    var DATE_LIKE = /\b(ago|temu|yesterday|wczoraj)\b|\d{4}[-\/.]\d{1,2}[-\/.]\d{1,2}|\d{1,2}[-\/.]\d{1,2}[-\/.]\d{4}|\p{L}{3,}\.?,?\s+(\d{1,2}(st|nd|rd|th)?,?\s+)?(19|20)\d{2}\b/iu;

    function shape(text) { return clean(text).slice(0, 60).replace(/\p{L}+|\d/gu, function (w) { return /\d/.test(w) ? '9' : DATE_WORDS.test(w) ? w.toLowerCase() : 'x'.repeat(w.length); }); }

    /** Gdzie i w jakim zapisie strona podaje daty; bez samych dat. */
    function dates() {
        var found = {};
        function add(w, value, el) {
            if (!value) return;
            var s = shape(value);
            var key = w + s + (el ? path(el) : '');
            if (found[key]) found[key].n++;
            else if (Object.keys(found).length < 60) found[key] = { w: w, s: s, p: el ? path(el) : '', l: el ? label(el) : '', m: el ? inMenu(el) : false, n: 1 };
        }
        var budget = 3000;
        function walk(node) {
            if (!node || typeof node !== 'object' || budget-- <= 0) return;
            ['uploadDate', 'datePublished', 'dateCreated', 'dateModified'].forEach(function (k) { if (typeof node[k] === 'string') add('ld.' + k, node[k]); });
            for (var k in node) if (node[k] && typeof node[k] === 'object') walk(node[k]);
        }
        Array.prototype.forEach.call(document.querySelectorAll('script[type*="ld+json" i]'), function (s) { try { walk(JSON.parse((s.textContent || '').replace(/[\u0000-\u001f]+/g, ' '))); } catch (e) {} });
        Array.prototype.forEach.call(document.querySelectorAll('meta[content]'), function (m) {
            var k = (m.getAttribute('property') || m.getAttribute('name') || m.getAttribute('itemprop') || '').slice(0, 40);
            if (/(date|time|published|modified)/i.test(k) && DATE_LIKE.test(m.getAttribute('content'))) add('meta.' + k, m.getAttribute('content'));
        });
        var all = document.body ? document.body.querySelectorAll('*') : [];
        for (var i = 0; i < all.length && i < 20000; i++) {
            var el = all[i];
            if (/^(SCRIPT|STYLE|NOSCRIPT|TEMPLATE|META)$/.test(el.tagName)) continue;
            if (el.getAttribute('datetime')) add('@datetime', el.getAttribute('datetime'), el);
            // Własny tekst elementu, bez dzieci: każda data liczy się raz.
            var own = '';
            for (var c = el.firstChild; c; c = c.nextSibling) if (c.nodeType === 3) own += c.nodeValue;
            own = clean(own);
            if (own.length >= 5 && own.length <= 60 && DATE_LIKE.test(own)) add('text', own, el);
        }
        return Object.keys(found).map(function (k) { return found[k]; }).sort(function (a, b) { return b.n - a.n; }).slice(0, 14);
    }

    /** Przyciski sortowania: kształt adresu, rozpoznana wartość i czy zostaje przy tym samym zapytaniu. */
    function sorts() {
        var VALUE = /^(latest|newest|new|recent|most[-_]recent|date|post_date|last[-_]time[-_]view[-_]date|upload|oldest|longest|duration|popular|most[-_]popular|most[-_]viewed|video_viewed|rating|top[-_]rated|random|relevance|asc|desc)$/i;
        var TEXT = /^(latest|newest|most recent|recent|new|date|upload date|date added|najnowsze|data|data dodania)( videos| first| filmy)?$/i;
        var out = [];
        var seen = {};
        var here = [];
        new URL(location.href).searchParams.forEach(function (v) { if (v) here.push(v); });
        var nodes = document.querySelectorAll('a[href], [data-parameters], select option[value]');
        for (var i = 0; i < nodes.length && i < 6000 && out.length < 12; i++) {
            var el = nodes[i];
            var u = el.tagName === 'A' ? link(el) : null;
            var vals = [];
            if (u) u.searchParams.forEach(function (v, k) { if (VALUE.test(v)) vals.push(k.slice(0, 20) + '=' + v); });
            (el.getAttribute('data-parameters') || '').split(';').forEach(function (p) { var at = p.indexOf(':'); if (at > 0 && VALUE.test(p.slice(at + 1))) vals.push(p.slice(0, Math.min(at, 20)) + ':' + p.slice(at + 1)); });
            if (el.tagName === 'OPTION' && VALUE.test(el.value)) vals.push('option=' + el.value);
            var named = TEXT.test(clean(el.textContent));
            if (!vals.length && !named) continue;
            var keeps = !!u && (u.pathname === location.pathname || here.length > 0) && here.every(function (v) { var ok = false; u.searchParams.forEach(function (x) { if (x === v) ok = true; }); return ok || VALUE.test(v) || /^\d+$/.test(v); });
            var f = u ? (mine(u) ? frame(parts(u), u, '') : 'other-host') : el.tagName.toLowerCase();
            var key = f + vals.join();
            if (seen[key]) continue;
            seen[key] = 1;
            out.push({ f: f, v: vals.join(','), d: named, q: keeps, p: path(el), m: inMenu(el) });
        }
        return out;
    }

    function data() {
        var ld = {};
        var scripts = document.querySelectorAll('script[type*="ld+json" i]');
        var budget = 3000;
        var broken = 0;
        function walk(node) {
            if (!node || typeof node !== 'object' || budget-- <= 0) return;
            var type = [].concat(node['@type'] || []).join('+');
            if (type) {
                var keys = Object.keys(node).filter(function (k) { return k[0] !== '@'; }).slice(0, 25);
                ld[type.slice(0, 40)] = keys.join(',').slice(0, 300);
            }
            for (var k in node) if (node[k] && typeof node[k] === 'object') walk(node[k]);
        }
        for (var i = 0; i < scripts.length && i < 30; i++) {
            try { walk(JSON.parse((scripts[i].textContent || '').replace(/[\u0000-\u001f]+/g, ' '))); } catch (e) { broken++; }
        }
        var metas = {};
        Array.prototype.forEach.call(document.querySelectorAll('meta[property], meta[name], meta[itemprop]'), function (m) {
            var k = (m.getAttribute('property') || m.getAttribute('name') || m.getAttribute('itemprop') || '').slice(0, 40);
            if (/^(og|video|article|twitter:title|description|keywords|actor|genre)/i.test(k)) metas[k] = (metas[k] || 0) + 1;
        });
        var props = {};
        Array.prototype.forEach.call(document.querySelectorAll('[itemprop]'), function (m) { var k = m.getAttribute('itemprop').slice(0, 30); props[k] = (props[k] || 0) + 1; });
        var shadow = 0;
        var nodes = document.querySelectorAll('*');
        for (var n = 0; n < nodes.length && n < 20000; n++) if (nodes[n].shadowRoot) shadow++;
        return { ld: ld, ldBad: broken, metas: metas, props: props, shadow: shadow, nodes: nodes.length, frames: document.querySelectorAll('iframe').length };
    }

    function map() {
        var groups = {};
        var outside = 0;
        all.forEach(function (l) {
            if (!mine(l.u)) { outside++; return; }
            if (!l.p.length) return;
            var f = frame(l.p, l.u, linkText(l.a));
            var key = f.replace(/\(\d+\)/g, '') + ' ' + (l.a.parentElement ? one(l.a.parentElement) : '');
            var g = groups[key];
            if (g) { g.n++; return; }
            groups[key] = { f: f, k: kindOf(l.p), n: 1, p: path(l.a), l: label(l.a), m: inMenu(l.a), t: plain(linkText(l.a)).split(' ').filter(Boolean).length };
        });
        // Najpierw działy i adresy z nazwą, bo one mówią o osobach i tagach; reszta według liczby.
        var list = Object.keys(groups).map(function (k) { return groups[k]; }).sort(function (a, b) {
            function weight(g) { return (g.k !== '-' ? 2000 : 0) + (/\{name/.test(g.f) ? 1000 : 0) + Math.min(g.n, 900); }
            return weight(b) - weight(a);
        });
        var d = data();
        d.ok = true;
        d.links = all.length;
        d.outside = outside;
        d.groups = list.slice(0, MAX_GROUPS);
        d.hidden = Math.max(0, list.length - MAX_GROUPS);
        d.dates = dates();
        d.sorts = sorts();
        return d;
    }

    /** Miejsca z nazwą: najgłębsze elementy z tym tekstem, atrybuty, skrypty i adresy linków. */
    function where(name) {
        var q = plain(name);
        var joined = q.replace(/ /g, '');
        if (joined.length < 2) return { ok: false };
        var found = {};
        var order = [];
        function has(t) { return (' ' + plain(t) + ' ').indexOf(' ' + q + ' ') >= 0; }
        function add(kind, el, exact) {
            var a = el.closest ? el.closest('a[href]') : null;
            var u = a ? link(a) : null;
            var p = u ? parts(u) : [];
            var f = !u ? '' : mine(u) ? frame(p, u, name) : 'other-host';
            var where = path(el);
            var key = kind + where + f.replace(/\(\d+\)/g, '');
            if (found[key]) { found[key].n++; return; }
            if (order.length >= MAX_PLACES) return;
            found[key] = { w: kind, p: where, f: f, k: u ? kindOf(p) : '', l: label(a || el), m: inMenu(el), e: !!exact, n: 1 };
            order.push(key);
        }
        var budget = 20000;
        (function visit(el) {
            if (budget-- <= 0 || /^(SCRIPT|STYLE|NOSCRIPT|TEMPLATE)$/.test(el.tagName) || !has(el.textContent)) return;
            var inner = Array.prototype.filter.call(el.children, function (c) { return !/^(SCRIPT|STYLE|NOSCRIPT|TEMPLATE)$/.test(c.tagName) && has(c.textContent); });
            if (inner.length) { inner.forEach(visit); return; }
            // Tekst elementu obejmuje też skrypty w nim, a te są opisane osobno.
            var own = el.textContent;
            if (el.querySelector('script, style, noscript, template')) {
                var copy = el.cloneNode(true);
                Array.prototype.forEach.call(copy.querySelectorAll('script, style, noscript, template'), function (s) { s.remove(); });
                own = copy.textContent;
            }
            if (has(own)) add('text', el, plain(own) === q);
        })(document.body);
        var nodes = document.querySelectorAll('*');
        for (var i = 0; i < nodes.length && i < 20000; i++) {
            var el = nodes[i];
            if (/^(SCRIPT|STYLE)$/.test(el.tagName)) {
                if (el.tagName === 'SCRIPT' && !el.src) {
                    var text = el.textContent || '';
                    if (text.length < 3000000 && has(text)) add('script' + (el.id ? '#' + el.id.slice(0, 24) : '') + (el.type ? '[' + el.type.slice(0, 24) + ']' : '') + ' len=' + text.length, el, false);
                }
                continue;
            }
            for (var j = 0; j < el.attributes.length; j++) {
                var at = el.attributes[j];
                if (at.name === 'style' || at.name === 'src' || at.name === 'srcset' || at.value.length > 20000) continue;
                var hit = has(at.value) || (at.name === 'href' && joined.length > 5 && plain(at.value).replace(/ /g, '').indexOf(joined) >= 0);
                // Link z tą nazwą w tekście jest już opisany wyżej.
                if (hit && !(at.name === 'href' && has(el.textContent))) add('@' + at.name.slice(0, 24), el, plain(at.value) === q);
            }
        }
        return { ok: true, places: order.map(function (k) { return found[k]; }) };
    }

    try {
        if (arg === 'map') return map();
        if (/^where:/.test(arg)) return where(arg.slice(6));
    } catch (e) {
        return { ok: false, error: String(e && e.message || e).slice(0, 120) };
    }
    return { ok: false };
})(window.__bgvsProbe)
