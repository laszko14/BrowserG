(function () {
    'use strict';
    // Wyszukiwarka wideo: odczyt listy wyników z bieżącej strony (miniatura, tytuł, link, czas trwania).
    // Skrypt jest wykonywany na żądanie przez ClintWebView.evaluateJavascript i zwraca obiekt (serializowany do JSON).
    var MAX_ITEMS = 200;
    var MAX_THUMBS = 3000;
    var THUMB = 'img, video[poster], [style*="background-image"]';
    var EXCLUDE = 'nav, header, footer, aside, [role="navigation"], [role="complementary"], [id*="comment" i], [class*="comment" i], [class*="sidebar" i], [id*="sidebar" i]';
    var AD_RE = /(^|[\s_-])(ad|ads|adv|advert|advertisement|banner|sponsor|sponsored|promo|adsbygoogle)([\s_-]|$)/i;
    var BAD_IMG = /(logo|sprite|icon|avatar|favicon|emoji|spacer|blank|pixel|badge|flag)[^/]*\.(png|jpe?g|gif|svg|webp)|\.svg(\?|$)/i;
    var NEXT_TEXT = /^\s*(next|next page|następna|nastepna|dalej|older|»|›|>|>>|→)\s*$/i;
    var CLOCK = /(?:^|[^\d:])((?:\d{1,2}:)?\d{1,2}:\d{2})(?!\d|:)/;

    function abs(u) {
        if (!u) return '';
        u = String(u).trim();
        if (!u || u.indexOf('data:') === 0 || u.indexOf('javascript:') === 0 || u.charAt(0) === '#') return '';
        try { return new URL(u, location.href).href; } catch (e) { return ''; }
    }

    function clean(text) {
        return String(text || '').replace(/\s+/g, ' ').trim();
    }

    function isAd(el) {
        if (el.tagName === 'INS') return true;
        if (AD_RE.test((el.getAttribute('class') || '') + ' ' + (el.id || ''))) return true;
        return !!el.querySelector('ins.adsbygoogle, iframe[id*="google_ads"], [data-ad-slot], [data-ad-client]');
    }

    function signatureOf(el) {
        var cls = (el.getAttribute('class') || '').trim().split(/\s+/).sort().join('.');
        return el.tagName + '|' + cls;
    }

    function bgUrl(el) {
        var s = el.getAttribute && el.getAttribute('style');
        if (!s) return '';
        var m = s.match(/background-image\s*:\s*url\(\s*['"]?([^'")]+)['"]?\s*\)/i);
        return m ? m[1] : '';
    }

    function pickSrcset(value) {
        if (!value) return '';
        var best = '';
        var bestW = -1;
        String(value).split(',').forEach(function (part) {
            var bits = part.trim().split(/\s+/);
            if (!bits[0]) return;
            var w = parseFloat(bits[1]) || 0;
            if (w >= bestW) { bestW = w; best = bits[0]; }
        });
        return best;
    }

    function imageOf(node) {
        if (node.tagName === 'VIDEO') return abs(node.getAttribute('poster'));
        if (node.tagName === 'IMG') {
            var cands = [
                node.getAttribute('data-src'), node.getAttribute('data-original'), node.getAttribute('data-lazy-src'),
                node.getAttribute('data-thumb'), node.getAttribute('data-thumb_url'), node.getAttribute('data-image'),
                pickSrcset(node.getAttribute('data-srcset')), pickSrcset(node.getAttribute('srcset')),
                node.currentSrc, node.getAttribute('src')
            ];
            for (var i = 0; i < cands.length; i++) {
                var u = abs(cands[i]);
                if (u && !BAD_IMG.test(u)) return u;
            }
            var pic = node.closest('picture');
            if (pic) {
                var s = pic.querySelector('source[srcset], source[data-srcset]');
                if (s) {
                    var p = abs(pickSrcset(s.getAttribute('srcset') || s.getAttribute('data-srcset')));
                    if (p) return p;
                }
            }
            return '';
        }
        return abs(bgUrl(node));
    }

    function parseClock(text) {
        var m = CLOCK.exec(text || '');
        if (!m) return 0;
        var parts = m[1].split(':').map(function (n) { return parseInt(n, 10); });
        var sec = 0;
        parts.forEach(function (n) { sec = sec * 60 + n; });
        return sec > 0 && sec < 86400 ? sec : 0;
    }

    function durationOf(card) {
        var meta = card.querySelector('[itemprop="duration"], meta[itemprop="duration"]');
        if (meta) {
            var iso = (meta.getAttribute('content') || meta.textContent || '').match(/^P?T?(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?$/i);
            if (iso && (iso[1] || iso[2] || iso[3])) return (+iso[1] || 0) * 3600 + (+iso[2] || 0) * 60 + (+iso[3] || 0);
        }
        var tagged = card.querySelectorAll('[class*="duration" i], [class*="length" i], [class*="time" i], [class*="runtime" i], time, [aria-label*="duration" i]');
        for (var i = 0; i < tagged.length; i++) {
            var sec = parseClock(tagged[i].textContent);
            if (sec) return sec;
        }
        var sec2 = parseClock(card.textContent);
        if (sec2) return sec2;
        var mins = /(?:^|\s)(\d{1,3})\s*(?:min|minut|m)\b/i.exec(card.textContent || '');
        if (mins) return parseInt(mins[1], 10) * 60;
        return 0;
    }

    function linkOf(card, thumb) {
        var a = null;
        if (thumb) a = thumb.closest('a[href]');
        if (!a || !abs(a.getAttribute('href'))) {
            if (card.tagName === 'A' && abs(card.getAttribute('href'))) a = card;
            else {
                var all = card.querySelectorAll('a[href]');
                var best = null;
                var bestLen = -1;
                for (var i = 0; i < all.length; i++) {
                    if (!abs(all[i].getAttribute('href'))) continue;
                    var len = clean(all[i].textContent).length + (all[i].getAttribute('title') ? 20 : 0);
                    if (len > bestLen) { bestLen = len; best = all[i]; }
                }
                a = best;
            }
        }
        return a;
    }

    function titleOf(card, anchor, thumb) {
        var cand = [];
        var heads = card.querySelectorAll('h1, h2, h3, h4, h5, h6, [class*="title" i], [class*="name" i], [itemprop="name"]');
        for (var i = 0; i < heads.length; i++) {
            var t = clean(heads[i].getAttribute('title') || heads[i].textContent);
            if (t.length >= 3) { cand.push(t); break; }
        }
        if (anchor) cand.push(clean(anchor.getAttribute('title')));
        if (thumb && thumb.getAttribute) cand.push(clean(thumb.getAttribute('alt') || thumb.getAttribute('title')));
        if (anchor) cand.push(clean(anchor.textContent));
        cand.push(clean(card.getAttribute && card.getAttribute('title')));
        for (var j = 0; j < cand.length; j++) {
            var text = cand[j].replace(/^\d{1,2}:\d{2}(:\d{2})?\s*/, '').replace(/\s*\d{1,2}:\d{2}(:\d{2})?\s*$/, '');
            if (text.length >= 3) return text.slice(0, 200);
        }
        return '';
    }

    // Karta = najwyższy przodek miniatury, który ma jeszcze najwyżej 2 różne linki i co najwyżej 3 miniatury.
    function cardFor(node) {
        var card = node;
        var depth = 0;
        while (card.parentElement && depth < 7) {
            var p = card.parentElement;
            var tag = p.tagName;
            if (tag === 'BODY' || tag === 'HTML' || tag === 'MAIN' || tag === 'UL' || tag === 'OL' || tag === 'SECTION') break;
            var links = {};
            var n = 0;
            var as = p.querySelectorAll('a[href]');
            for (var i = 0; i < as.length && n < 6; i++) {
                var h = abs(as[i].getAttribute('href'));
                if (h && !links[h]) { links[h] = 1; n++; }
            }
            if (n > 2 || p.querySelectorAll(THUMB).length > 3) break;
            card = p;
            depth++;
        }
        return card;
    }

    function collect() {
        var thumbs = document.querySelectorAll(THUMB);
        var limit = Math.min(thumbs.length, MAX_THUMBS);
        var seen = new Set();
        var entries = [];
        for (var i = 0; i < limit; i++) {
            var node = thumbs[i];
            if (node.closest(EXCLUDE) && !node.closest('main, [role="main"], #content, #main')) continue;
            var img = imageOf(node);
            if (!img && node.tagName !== 'VIDEO') continue;
            var card = cardFor(node);
            if (seen.has(card)) continue;
            if (isAd(card)) continue;
            var a = linkOf(card, node);
            if (!a) continue;
            var href = abs(a.getAttribute('href'));
            if (!href) continue;
            try {
                var u = new URL(href);
                if (u.protocol !== 'http:' && u.protocol !== 'https:') continue;
                if (u.href.split('#')[0] === location.href.split('#')[0]) continue;
            } catch (e) { continue; }
            seen.add(card);
            entries.push({ card: card, node: node, a: a, href: href, img: img });
        }
        return entries;
    }

    function extract() {
        var entries = collect();
        // Grupy po (rodzic + sygnatura karty): największa grupa to właściwa lista wyników, pozostałe to polecane i boczne.
        var groups = new Map();
        entries.forEach(function (e) {
            var key = e.card.parentElement;
            var map = groups.get(key);
            if (!map) { map = {}; groups.set(key, map); }
            var sig = signatureOf(e.card);
            (map[sig] = map[sig] || []).push(e);
        });
        var list = [];
        groups.forEach(function (map, parent) {
            for (var sig in map) list.push({ parent: parent, sig: sig, items: map[sig] });
        });
        list.sort(function (x, y) { return y.items.length - x.items.length; });
        var rank = new Map();
        list.forEach(function (g, i) { g.items.forEach(function (e) { rank.set(e, i); }); });
        var out = [];
        var urls = new Set();
        entries.forEach(function (e) {
            if (urls.has(e.href) || out.length >= MAX_ITEMS) return;
            var title = titleOf(e.card, e.a, e.node);
            if (!title) return;
            urls.add(e.href);
            out.push({ u: e.href, t: title, i: e.img, d: durationOf(e.card), g: Math.min(rank.get(e) || 0, 9) });
        });
        return out;
    }

    function findNext() {
        var a = document.querySelector('link[rel~="next"][href], a[rel~="next"][href]');
        if (!a) {
            var cands = document.querySelectorAll('a[href]');
            for (var i = 0; i < cands.length && i < 1500; i++) {
                var el = cands[i];
                var label = (el.getAttribute('aria-label') || el.getAttribute('title') || el.textContent || '');
                if (NEXT_TEXT.test(label) || /(^|\s)next(\s|$)/i.test(el.className || '')) { a = el; break; }
            }
        }
        if (!a) return '';
        try {
            var u = new URL(a.getAttribute('href'), location.href);
            if (u.origin !== location.origin) return '';
            u.hash = '';
            return u.href;
        } catch (e) { return ''; }
    }

    return { rs: document.readyState, url: location.href, title: document.title || '', items: extract(), next: findNext() };
})()
