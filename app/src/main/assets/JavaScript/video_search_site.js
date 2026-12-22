(function (action) {
    'use strict';
    // „Sprawdź stronę”: czego szukać dalej na otwartej stronie. Aplikacja ustawia window.__bgvsSite przed wykonaniem:
    // 'home' (opis strony, wyszukiwarka i spisy działów), 'links' (linki z nazwami) albo 'submit:słowo' (wpisanie w pole szukania).
    // Muszą odpowiadać listom w VideoSearchSections.kt.
    var PERSON = /^(actors?|actress(es)?|pornstars?|models?|performers?|casts?|stars?|modelki|modelka|aktorki|aktorka|aktorzy|gwiazdy)$/i;
    var TAG = /^(tags?|tagi|categor(y|ies)|genres?|kategori[ae]|gatunki)$/i;
    var STUDIO = /^(studios?|studia|wytw[oó]rni[ae]|productions?|producers?|labels?|networks?|paysites?|brands?)$/i;
    var CHANNEL = /^(channels?|kana[lł]y|sites?)$/i;
    var QUERY = /^(q|query|s|search|search_query|searchquery|keywords?|k|kw|term|text|find|wd|w|key|searchword|search_keyword)$/i;
    var SEARCHY = /search|szukaj|find|suche|recherche|buscar/i;

    function clean(t) { return String(t || '').replace(/\s+/g, ' ').trim(); }

    function own(href) {
        try {
            var u = new URL(String(href || '').trim().replace(/&amp;/gi, '&'), location.href);
            if (u.protocol !== 'http:' && u.protocol !== 'https:') return null;
            if (u.hostname.replace(/^www\./, '') !== location.hostname.replace(/^www\./, '')) return null;
            u.hash = '';
            return u;
        } catch (e) { return null; }
    }

    function parts(u) { return u.pathname.split('/').filter(Boolean).map(function (p) {
        try { p = decodeURIComponent(p); } catch (e) {}
        return p.replace(/\.(html?|php)$/i, '');
    }); }

    /** Pole szukania strony: im więcej śladów, tym lepsze; ukryte pod lupą też się liczy. */
    function searchInput() {
        var best = null;
        var bestScore = 0;
        var inputs = document.querySelectorAll('input[type="search"], input[type="text"], input:not([type])');
        for (var i = 0; i < inputs.length && i < 200; i++) {
            var el = inputs[i];
            if (el.disabled || el.readOnly) continue;
            var form = el.form;
            var score = 0;
            if (el.type === 'search') score += 3;
            if (QUERY.test(el.name || '')) score += 3;
            if (SEARCHY.test((el.placeholder || '') + ' ' + (el.getAttribute('aria-label') || '') + ' ' + (el.id || '') + ' ' + (el.getAttribute('class') || ''))) score += 2;
            if (form && SEARCHY.test((form.getAttribute('role') || '') + ' ' + (form.id || '') + ' ' + (form.getAttribute('class') || '') + ' ' + (form.getAttribute('action') || ''))) score += 2;
            if (form && form.querySelector('input[type="password"], input[type="email"]')) score = 0;
            if (score > bestScore) { bestScore = score; best = el; }
        }
        return bestScore >= 2 ? best : null;
    }

    /** `SearchAction` z danych strony (JSON-LD): adres z miejscem na tekst zamienionym na {q}. */
    function searchAction() {
        var found = '';
        var budget = 3000;
        function walk(node) {
            if (!node || typeof node !== 'object' || found || budget-- <= 0) return;
            if (/SearchAction$/.test([].concat(node['@type'] || []).join(' '))) {
                var target = [].concat(node.target || [])[0];
                var text = target && typeof target === 'object' ? target.urlTemplate : target;
                if (typeof text === 'string') found = text.replace(/\{[^}]*\}/, '{q}');
            }
            for (var key in node) if (node[key] && typeof node[key] === 'object') walk(node[key]);
        }
        var scripts = document.querySelectorAll('script[type*="ld+json" i]');
        for (var i = 0; i < scripts.length && i < 30; i++) {
            try { walk(JSON.parse((scripts[i].textContent || '').replace(/[\u0000-\u001f]+/g, ' '))); } catch (e) {}
        }
        if (found.indexOf('{q}') < 0) return '';
        try { return new URL(found.replace('{q}', '__bgvsq__'), location.href).href.replace('__bgvsq__', '{q}'); } catch (e) { return ''; }
    }

    function platform() {
        var gen = document.querySelector('meta[name="generator"]');
        if ((gen && /wordpress/i.test(gen.getAttribute('content') || '')) || document.querySelector('link[href*="/wp-content/" i], script[src*="/wp-content/" i]')) return 'wp';
        if (document.querySelector('[data-block-id][data-parameters], [id^="list_videos_"], [id^="custom_list_videos_"]')) return 'kvs';
        return '';
    }

    /** Spisy osób, tagów, wytwórni i kanałów: linki, których ostatnia część adresu to sama nazwa działu (`/models/`). */
    function indexes() {
        var out = { p: [], t: [], s: [], c: [] };
        var seen = {};
        var as = document.querySelectorAll('a[href]');
        for (var i = 0; i < as.length && i < 5000; i++) {
            var u = own(as[i].getAttribute('href'));
            if (!u || seen[u.href]) continue;
            seen[u.href] = 1;
            var p = parts(u);
            if (!p.length || p.length > 3 || u.search) continue;
            var last = p[p.length - 1];
            var list = PERSON.test(last) ? out.p : TAG.test(last) ? out.t : STUDIO.test(last) ? out.s : CHANNEL.test(last) ? out.c : null;
            if (list && list.length < 4) list.push(u.href);
        }
        // „Tagi” są zwykle pełniejsze niż „kategorie”.
        out.t.sort(function (a, b) { return (/tag/i.test(b) ? 1 : 0) - (/tag/i.test(a) ? 1 : 0); });
        return out;
    }

    function home() {
        var api = document.querySelector('link[rel="https://api.w.org/"][href]');
        var osd = document.querySelector('link[rel~="search"][type="application/opensearchdescription+xml"][href]');
        var osdUrl = osd ? own(osd.getAttribute('href')) : null;
        return {
            ok: true, url: location.href, origin: location.origin, platform: platform(), api: api ? api.href : '', osd: osdUrl ? osdUrl.href : '',
            action: searchAction(), input: !!searchInput(), index: indexes()
        };
    }

    /** Linki z nazwami do porównania adresów działów. Z menu i stopki tylko te, które prowadzą do działu. */
    function links() {
        var out = [];
        var seen = {};
        var as = document.querySelectorAll('a[href]');
        for (var i = 0; i < as.length && i < 6000 && out.length < 400; i++) {
            var a = as[i];
            var u = own(a.getAttribute('href'));
            if (!u || seen[u.href]) continue;
            var p = parts(u);
            if (!p.length) continue;
            var section = p.slice(0, -1).some(function (s) { return PERSON.test(s) || TAG.test(s) || STUDIO.test(s) || CHANNEL.test(s); });
            if (!section && a.closest('nav, header, footer')) continue;
            var img = a.querySelector('img[alt]');
            var text = clean(a.getAttribute('title')) || clean(a.textContent) || (img ? clean(img.getAttribute('alt')) : '');
            if (text.length < 2 || text.length > 120) continue;
            seen[u.href] = 1;
            out.push({ u: u.href, t: text });
        }
        return { ok: true, links: out };
    }

    function submit(word) {
        var el = searchInput();
        if (!el) return { ok: false };
        el.focus();
        var setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
        setter.call(el, word);
        el.dispatchEvent(new Event('input', { bubbles: true }));
        el.dispatchEvent(new Event('change', { bubbles: true }));
        // Najpierw Enter: strony bez formularza słuchają właśnie jego. Strona, która go obsłużyła, zatrzymuje zdarzenie.
        var handled = !el.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true, cancelable: true }));
        el.dispatchEvent(new KeyboardEvent('keyup', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }));
        if (!handled && el.form) {
            if (typeof el.form.requestSubmit === 'function') el.form.requestSubmit(); else el.form.submit();
        }
        return { ok: true };
    }

    try {
        if (action === 'home') return home();
        if (action === 'links') return links();
        if (/^submit:/.test(action)) return submit(action.slice(7));
    } catch (e) {
        return { ok: false, error: String(e && e.message || e).slice(0, 120) };
    }
    return { ok: false };
})(window.__bgvsSite)
