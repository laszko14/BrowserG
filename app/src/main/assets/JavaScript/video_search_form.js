(function () {
    'use strict';
    // Wyszukiwarka wideo → „Dodaj bieżącą stronę”: odgadnij adres wyszukiwania ze strony (formularz GET albo parametr w adresie).
    var QUERY_NAMES = /^(q|query|s|search|search_query|searchquery|keyword|keywords|k|kw|term|text|find|wd|w|key|searchword|search_keyword)$/i;
    var QUERY_PARAMS = QUERY_NAMES;

    function siteName() {
        var og = document.querySelector('meta[property="og:site_name"]');
        var name = og && og.getAttribute('content');
        if (!name) name = location.hostname.replace(/^www\./, '');
        return String(name).trim().slice(0, 40);
    }

    function fromForm() {
        var forms = document.querySelectorAll('form');
        var best = null;
        var bestScore = 0;
        for (var i = 0; i < forms.length; i++) {
            var f = forms[i];
            var method = (f.getAttribute('method') || 'get').toLowerCase();
            if (method !== 'get') continue;
            var input = f.querySelector('input[type="search"], input[type="text"][name], input:not([type])[name]');
            if (!input || !input.name) continue;
            var score = 1;
            if (input.type === 'search') score += 2;
            if (QUERY_NAMES.test(input.name)) score += 2;
            if (/search|szukaj|find/i.test((f.getAttribute('role') || '') + (f.id || '') + (f.className || '') + (f.getAttribute('action') || ''))) score += 1;
            if (f.getClientRects().length) score += 1;
            if (score > bestScore) { bestScore = score; best = { form: f, input: input }; }
        }
        if (!best) return '';
        try {
            var action = new URL(best.form.getAttribute('action') || location.href, location.href);
            var parts = [];
            Array.prototype.forEach.call(best.form.elements, function (el) {
                if (!el.name || el.disabled) return;
                if (el === best.input) { parts.push(encodeURIComponent(el.name) + '=%7Bq%7D'); return; }
                if (el.type === 'hidden' && el.value !== undefined) parts.push(encodeURIComponent(el.name) + '=' + encodeURIComponent(el.value));
            });
            action.search = '';
            action.hash = '';
            return action.href + '?' + parts.join('&');
        } catch (e) { return ''; }
    }

    function fromAddress() {
        try {
            var u = new URL(location.href);
            var keys = [];
            u.searchParams.forEach(function (v, k) { if (QUERY_PARAMS.test(k) && v) keys.push(k); });
            if (!keys.length) return '';
            var out = u.origin + u.pathname + '?';
            var parts = [];
            u.searchParams.forEach(function (v, k) {
                if (k === keys[0]) parts.push(encodeURIComponent(k) + '=%7Bq%7D');
                else if (!/^(page|p|pg|paged)$/i.test(k)) parts.push(encodeURIComponent(k) + '=' + encodeURIComponent(v));
            });
            return out + parts.join('&');
        } catch (e) { return ''; }
    }

    var tpl = fromAddress() || fromForm();
    if (tpl) tpl = tpl.replace(/%7Bq%7D/gi, '{q}');
    return { name: siteName(), template: tpl, host: location.hostname, origin: location.origin };
})()
