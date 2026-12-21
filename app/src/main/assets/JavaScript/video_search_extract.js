(function () {
    'use strict';
    // Wyszukiwarka wideo: odczyt listy wyników z bieżącej strony (miniatura, tytuł, link, czas trwania).
    // Skrypt jest wykonywany na żądanie przez ClintWebView.evaluateJavascript i zwraca obiekt (serializowany do JSON).
    var MAX_ITEMS = 600;
    var MAX_THUMBS = 3000;
    var THUMB = 'img, video[poster], [style*="background-image"], [data-bg], [data-background-image]';
    var EXCLUDE = 'nav, header, footer, aside, [role="navigation"], [role="complementary"], [id*="comment" i], [class*="comment" i], [class*="sidebar" i], [id*="sidebar" i]';
    var AD_RE = /(^|[\s_-])(ad|ads|adv|advert|advertisement|banner|sponsor|sponsored|promo|adsbygoogle)([\s_-]|$)/i;
    var BAD_IMG = /(logo|sprite|icon|avatar|favicon|emoji|spacer|blank|pixel|badge|flag)[^/]*\.(png|jpe?g|gif|svg|webp)|\.svg(\?|$)/i;
    var NEXT_TEXT = /^\s*(next|next page|następna|nastepna|następna strona|nastepna strona|dalej|starsze|older|weiter|nächste|suivant|siguiente|successivo|próxima|далее|следующая|»|›|>|>>|→|⟩|❯)\s*$/i;
    var MORE_TEXT = /^\s*(\+\s*)?(pokaż więcej|pokaz wiecej|załaduj więcej|zaladuj wiecej|wczytaj więcej|więcej wyników|wiecej wynikow|więcej filmów|więcej|load more|show more|more results|see more|view more|more videos|load more videos|mehr laden|mehr anzeigen|plus de résultats|voir plus|cargar más|ver más|carica altri|mostra altri|carregar mais|ещё|показать ещё|загрузить ещё)\s*(…|\.\.\.)?\s*$/i;
    var PAGER = /(pagination|paginat|pager|paging|page-numbers|pagenav|page-nav|pages|stronicow)/i;
    var CLOCK = /(?:^|[^\d:])((?:\d{1,2}:)?\d{1,2}:\d{2})(?!\d|:)/;

    function abs(u) {
        if (!u) return '';
        // Podwójnie zakodowane encje w atrybutach (`&amp;amp;`) dają w adresie dosłowne `&amp;`.
        u = String(u).trim().replace(/&amp;/gi, '&');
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
        if (node.tagName === 'VIDEO') return abs(node.getAttribute('poster') || node.getAttribute('data-poster'));
        if (node.tagName === 'IMG') {
            var cands = [
                node.getAttribute('data-src'), node.getAttribute('data-original'), node.getAttribute('data-lazy-src'),
                node.getAttribute('data-thumb'), node.getAttribute('data-thumb_url'), node.getAttribute('data-image'),
                node.getAttribute('data-lazy'), node.getAttribute('data-echo'), node.getAttribute('data-url'),
                node.getAttribute('data-thumbnail'), node.getAttribute('data-mediumthumb'), node.getAttribute('data-preview'),
                node.getAttribute('data-webp'), node.getAttribute('lazy-src'), node.getAttribute('data-poster'),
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
        return abs(bgUrl(node) || node.getAttribute('data-bg') || node.getAttribute('data-background-image'));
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

    function visible(el) {
        if (!el || !el.getClientRects || el.getClientRects().length === 0) return false;
        var st = getComputedStyle(el);
        return st.visibility !== 'hidden' && st.display !== 'none' && st.pointerEvents !== 'none';
    }

    function disabled(el) {
        return el.disabled || el.getAttribute('aria-disabled') === 'true' || /(^|\s|-)disabled(\s|$)/i.test(el.getAttribute('class') || '');
    }

    function sameOrigin(href) {
        try {
            var u = new URL(String(href || '').trim().replace(/&amp;/gi, '&'), location.href);
            if (u.protocol !== 'http:' && u.protocol !== 'https:') return '';
            if (u.hostname.replace(/^www\./, '') !== location.hostname.replace(/^www\./, '')) return '';
            u.hash = '';
            return u.href;
        } catch (e) { return ''; }
    }

    function here() { return location.href.split('#')[0]; }

    function inPager(el) {
        for (var p = el, d = 0; p && d < 5; p = p.parentElement, d++) {
            var s = (p.getAttribute && ((p.getAttribute('class') || '') + ' ' + (p.id || '') + ' ' + (p.getAttribute('aria-label') || '') + ' ' + (p.getAttribute('role') || ''))) || '';
            if (PAGER.test(s) || p.tagName === 'NAV') return true;
        }
        return false;
    }

    // Paginacja: bieżący numer strony i linki z numerami (do wyznaczania wzorca adresu po stronie aplikacji).
    /**
     * Adres linku paginacji. Część silników (np. KVS) ma w href tylko „#…”, a numer strony w data-parameters
     * („q:kot;from_videos+from_albums:2”), i doładowuje listę skryptem. Wtedy budujemy zwykły adres: bieżący adres
     * plus brakujące parametry, który serwer też rozumie. Obsługujemy też data-href / data-url.
     */
    function hrefOf(a) {
        var raw = a.getAttribute('href');
        var u = sameOrigin(raw);
        if (u && u !== here() && !/^\s*(#|javascript:)/i.test(raw || '')) return u;
        // data-href / data-url tylko wtedy, gdy prowadzą gdzie indziej niż bieżąca strona (często jest tam samo „#”).
        var alt = a.getAttribute('data-href') || a.getAttribute('data-url');
        var altUrl = alt && !/^\s*(#|javascript:)/i.test(alt) ? sameOrigin(alt) : '';
        if (altUrl && altUrl !== here()) return altUrl;
        var params = a.getAttribute('data-parameters');
        if (!params) return u;
        try {
            var url = new URL(location.href);
            url.hash = '';
            var added = false;
            // KVS: blok wyników da się pobrać bezpośrednio (mode=async&function=get_block), bez całej strony.
            var block = a.getAttribute('data-block-id');
            if (block && !url.searchParams.has('block_id')) {
                url.searchParams.set('mode', 'async');
                url.searchParams.set('function', 'get_block');
                url.searchParams.set('block_id', block);
            }
            params.split(';').forEach(function (pair) {
                var i = pair.indexOf(':');
                if (i < 1) return;
                var value = pair.slice(i + 1).trim();
                if (!value) return;
                // Numery stron bywają z zerem na początku („02”); liczby podmieniamy zawsze (bieżący adres może mieć już =2).
                var numeric = /^\d+$/.test(value);
                if (numeric) value = String(parseInt(value, 10));
                pair.slice(0, i).split('+').forEach(function (key) {
                    key = key.trim();
                    if (!key || (url.searchParams.has(key) && !numeric)) return;
                    if (url.searchParams.get(key) === value) return;
                    url.searchParams.set(key, value);
                    added = true;
                });
            });
            return added ? url.href : u;
        } catch (e) { return u; }
    }

    function pager() {
        var links = [];
        var urls = {};
        var cur = 0;
        // Także elementy bez href z numerem w data-parameters (paginacja doładowywana skryptem).
        var as = document.querySelectorAll('a[href], [data-parameters]');
        var numbered = [];
        for (var i = 0; i < as.length && i < 4000; i++) {
            var text = clean(as[i].textContent);
            if (!/^\d{1,3}$/.test(text)) continue;
            numbered.push(as[i]);
        }
        numbered.forEach(function (a) {
            var n = parseInt(clean(a.textContent), 10);
            var u = hrefOf(a);
            if (!u || n < 1) return;
            // Liczby poza blokiem paginacji (np. licznik komentarzy) liczą się tylko, gdy numer jest w samym adresie.
            if (!inPager(a) && u.indexOf(String(n)) < 0) return;
            if (a.getAttribute('aria-current') === 'page' || /(^|\s|-)(active|current|selected)(\s|$)/i.test(a.getAttribute('class') || '')) { cur = n; return; }
            if (u === here() || urls[u]) return;
            urls[u] = 1;
            if (links.length < 40) links.push({ u: u, n: n });
        });
        if (!cur) {
            var marks = document.querySelectorAll('[aria-current="page"], .pagination .active, .pagination .current, .pager .active, .pager .current, span.current, li.active > span, li.current > span, .page-numbers.current, li.page-current, .pagination .page-current');
            for (var k = 0; k < marks.length; k++) {
                var t = clean(marks[k].textContent);
                if (/^\d{1,3}$/.test(t)) { cur = parseInt(t, 10); break; }
            }
        }
        return { cur: cur || 1, links: links };
    }

    function findNext(pg) {
        var a = null;
        var cands = document.querySelectorAll('link[rel~="next"][href], a[rel~="next"][href]');
        for (var c = 0; c < cands.length && !a; c++) if (sameOrigin(cands[c].getAttribute('href')) && !disabled(cands[c])) a = cands[c];
        if (!a) {
            // Także linki bez href (KVS: data-href="#" + data-parameters), które hrefOf zamienia na adres.
            var all = document.querySelectorAll('a[href], a[data-href], a[data-parameters]');
            for (var i = 0; i < all.length && i < 4000; i++) {
                var el = all[i];
                if (disabled(el)) continue;
                var label = clean(el.getAttribute('aria-label') || el.getAttribute('title') || el.textContent || '');
                var cls = (el.getAttribute('class') || '') + ' ' + (el.parentElement ? el.parentElement.getAttribute('class') || '' : '');
                if (NEXT_TEXT.test(label) || /(^|\s|-|_)next(\s|-|_|$)/i.test(cls) || /^(next|następna|nastepna)( page| strona)?$/i.test(clean(el.getAttribute('aria-label') || ''))) { a = el; break; }
            }
        }
        var u = a ? hrefOf(a) : '';
        if (!u || u === here()) {
            // Blok z numerami: link o numerze o 1 większym niż bieżący.
            u = '';
            for (var j = 0; j < pg.links.length; j++) if (pg.links[j].n === pg.cur + 1) { u = pg.links[j].u; break; }
        }
        return u === here() ? '' : u;
    }

    function findMore() {
        var nodes = document.querySelectorAll('button, a, [role="button"], input[type="button"], input[type="submit"], [onclick], [class*="more" i]');
        for (var i = 0; i < nodes.length && i < 3000; i++) {
            var el = nodes[i];
            var text = clean(el.tagName === 'INPUT' ? el.value : (el.textContent || el.getAttribute('aria-label') || ''));
            if (text.length > 40 || !MORE_TEXT.test(text)) continue;
            if (disabled(el) || !visible(el)) continue;
            if (el.closest('header, footer, [class*="comment" i]')) continue;
            return text;
        }
        return '';
    }

    // Obserwacja zmian DOM: aplikacja czeka, aż strona przestanie dokładać treść, zamiast stałego opóźnienia.
    if (!window.__bgvsDoc) {
        window.__bgvsDoc = String(Date.now()) + Math.random().toString(36).slice(2, 8);
        window.__bgvsMut = Date.now();
        try {
            new MutationObserver(function () { window.__bgvsMut = Date.now(); })
                .observe(document.documentElement, { childList: true, subtree: true });
        } catch (e) {}
    }

    function lazyCount() {
        var n = 0;
        var imgs = document.images;
        for (var i = 0; i < imgs.length && i < 3000; i++) {
            var src = imgs[i].getAttribute('src') || '';
            if (!src || src.indexOf('data:') === 0 || (imgs[i].loading === 'lazy' && !imgs[i].complete)) n++;
        }
        return n;
    }

    var pg = pager();
    var items = extract();
    var scroller = document.scrollingElement || document.documentElement;
    return {
        rs: document.readyState, url: location.href, title: document.title || '', items: items, next: findNext(pg),
        pl: pg.links, cur: pg.cur, more: findMore(), doc: window.__bgvsDoc, quiet: Date.now() - (window.__bgvsMut || 0),
        lz: lazyCount(), h: scroller ? scroller.scrollHeight : 0, y: scroller ? scroller.scrollTop : 0
    };
})()
