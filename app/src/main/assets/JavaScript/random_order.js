(function () {
    'use strict';
    if (window.top !== window) return;
    if (window.__clintRandomOrder) return;
    window.__clintRandomOrder = true;

    var L = __CLINT_RO_LABELS__;
    var MIN_CARDS = 8;
    var MAX_PAGES = 12;
    var MAX_CARDS = 600;
    var MAX_IMAGES_SCANNED = 4000;
    var DURATION = /(^|\s)(\d{1,2}:)?\d{1,2}:\d{2}(\s|$)/;
    var NEXT_TEXT = /^\s*(next|next page|następna|nastepna|dalej|older|»|›|>|>>|→)\s*$/i;

    var THUMB = 'img, video, [style*="background-image"]';
    var EXCLUDE = 'nav, header, footer, aside, [role="navigation"], [role="complementary"], [id*="comment" i], [class*="comment" i]';
    var AD_RE = /(^|[\s_-])(ad|ads|adv|advert|advertisement|banner|sponsor|sponsored|promo|adsbygoogle)([\s_-]|$)/i;
    var NATIVE_RE = /^\s*(🔀\s*)?(random|shuffle|randomize|losowo|losowe|losuj|mieszaj|przetasuj)(\s+(video|videos|film|filmy|order|sort|play|mode|kolejność))?\s*[»›>]?\s*$/i;
    var NATIVE_HREF = /[?&](sort|order|orderby|sorting|sort_by)=(rand|random|shuffle)|\/(random|shuffle)(\/|$|\?)/i;
    var LOAD_MORE = /^\s*(load more|show more|more videos|more|więcej|załaduj więcej|pokaż więcej|wczytaj więcej)\s*$/i;
    // false: przycisk pojawia się także na stronach z własnym losowaniem (decyzja 0.9.32).
    var RESPECT_NATIVE = false;
    var HIDE_KEY = '__clintRandomOrderHidden';

    var button = null;
    var state = { container: null, signature: '', busy: false, cancel: false, loaded: false, key: '', off: false };
    var scanTimer = 0;
    var observer = null;
    var listObserver = null;

    function hostDisabled() {
        var host = location.hostname.toLowerCase().replace(/^www\./, '');
        var list = L.hosts || [];
        for (var i = 0; i < list.length; i++) {
            var h = String(list[i]).toLowerCase();
            if (host === h || host.endsWith('.' + h)) return true;
        }
        try { if (sessionStorage.getItem(HIDE_KEY) === location.hostname) return true; } catch (e) {}
        return false;
    }

    if (hostDisabled()) return;

    function isAd(el) {
        if (el.tagName === 'INS') return true;
        if (AD_RE.test((el.getAttribute('class') || '') + ' ' + (el.id || ''))) return true;
        return !!el.querySelector('ins.adsbygoogle, iframe[id*="google_ads"], [data-ad-slot], [data-ad-client]');
    }

    function hasNativeRandom() {
        var els = document.querySelectorAll('a[href], button, [role="button"], option, summary');
        var limit = Math.min(els.length, 800);
        for (var i = 0; i < limit; i++) {
            var el = els[i];
            if (el === button || (state.container && state.container.contains(el))) continue;
            var text = (el.getAttribute('aria-label') || el.getAttribute('title') || el.textContent || '').trim();
            if (text.length <= 24 && NATIVE_RE.test(text)) return true;
            var href = el.tagName === 'A' ? el.getAttribute('href') : '';
            if (href && NATIVE_HREF.test(href)) return true;
        }
        return false;
    }

    function signatureOf(el) {
        var cls = (el.getAttribute('class') || '').trim().split(/\s+/).sort().join('.');
        return el.tagName + '|' + cls;
    }

    function hrefOf(card, base) {
        var a = card.tagName === 'A' ? card : card.querySelector('a[href]');
        var h = a ? a.getAttribute('href') : '';
        if (!h) return '';
        try { return new URL(h, base || location.href).href; } catch (e) { return h; }
    }

    function detect(doc, wantSignature) {
        var imgs = doc.querySelectorAll(THUMB);
        var groups = new Map();
        var limit = Math.min(imgs.length, MAX_IMAGES_SCANNED);
        for (var i = 0; i < limit; i++) {
            var node = imgs[i];
            for (var depth = 0; depth < 6 && node && node.parentElement; depth++) {
                var parent = node.parentElement;
                var tag = parent.tagName;
                if (tag === 'BODY' || tag === 'HTML') break;
                var set = groups.get(parent);
                if (!set) { set = new Set(); groups.set(parent, set); }
                set.add(node);
                node = parent;
            }
        }
        var best = null;
        groups.forEach(function (children, parent) {
            if (children.size < MIN_CARDS) return;
            var counts = {};
            children.forEach(function (c) {
                var s = signatureOf(c);
                counts[s] = (counts[s] || 0) + 1;
            });
            var sig = wantSignature && counts[wantSignature] ? wantSignature : '';
            if (!sig) {
                var top = 0;
                for (var k in counts) if (counts[k] > top) { top = counts[k]; sig = k; }
            }
            var cards = [];
            children.forEach(function (c) {
                if (signatureOf(c) !== sig) return;
                if (!c.querySelector('a[href]') && c.tagName !== 'A') return;
                if (c.querySelectorAll(THUMB).length > 3) return;
                if (isAd(c)) return;
                cards.push(c);
            });
            if (cards.length < MIN_CARDS) return;
            if (parent.closest(EXCLUDE) || isAd(parent)) return;
            if (!best || cards.length > best.cards.length) {
                best = { container: parent, signature: sig, cards: cards };
            }
        });
        return best;
    }

    function looksLikeVideoList(found) {
        if (!found) return false;
        if (found.container.closest(EXCLUDE)) return false;
        var withDuration = 0;
        for (var i = 0; i < found.cards.length; i++) {
            var c = found.cards[i];
            if (c.querySelector('video') || DURATION.test(c.textContent || '')) withDuration++;
        }
        return withDuration >= found.cards.length * 0.25 || found.cards.length >= 16;
    }

    function findNext(doc, base) {
        var a = doc.querySelector('link[rel~="next"][href], a[rel~="next"][href]');
        if (!a) {
            var cands = doc.querySelectorAll('a[href]');
            for (var i = 0; i < cands.length; i++) {
                var el = cands[i];
                var label = (el.getAttribute('aria-label') || el.getAttribute('title') || el.textContent || '');
                if (NEXT_TEXT.test(label) || /(^|\s)next(\s|$)/i.test(el.className || '')) { a = el; break; }
            }
        }
        if (!a) return '';
        try {
            var u = new URL(a.getAttribute('href'), base);
            if (u.origin !== location.origin) return '';
            u.hash = '';
            return u.href;
        } catch (e) { return ''; }
    }

    // Strony bez linku „następna”: zgadnij kolejny adres z parametru ?page=N, /page/N/ lub końcowego /N/.
    function guessNext(url, speculative) {
        try {
            var u = new URL(url);
            var params = ['page', 'p', 'pg', 'paged', 'pagenum', 'strona'];
            for (var i = 0; i < params.length; i++) {
                var v = u.searchParams.get(params[i]);
                if (v && /^\d{1,4}$/.test(v)) { u.searchParams.set(params[i], String(parseInt(v, 10) + 1)); u.hash = ''; return u.href; }
            }
            var m = u.pathname.match(/^(.*\/(?:page|strona|p)\/)(\d{1,4})(\/?)$/i);
            if (m) { u.pathname = m[1] + (parseInt(m[2], 10) + 1) + m[3]; u.hash = ''; return u.href; }
            if (speculative && !/\/\d+\/?$/.test(u.pathname)) { u.searchParams.set('page', '2'); u.hash = ''; return u.href; }
        } catch (e) {}
        return '';
    }

    function absolutize(card, base) {
        var attrs = ['href', 'src', 'data-src', 'data-original', 'data-lazy-src', 'data-thumb', 'poster'];
        var nodes = card.querySelectorAll('a[href], img, source, video, [data-thumb]');
        var all = [card].concat(Array.prototype.slice.call(nodes));
        all.forEach(function (n) {
            attrs.forEach(function (name) {
                var v = n.getAttribute && n.getAttribute(name);
                if (!v || v.indexOf('data:') === 0) return;
                try { n.setAttribute(name, new URL(v, base).href); } catch (e) {}
            });
            if (n.tagName === 'IMG') {
                var lazy = n.getAttribute('data-src') || n.getAttribute('data-original') || n.getAttribute('data-lazy-src');
                var cur = n.getAttribute('src') || '';
                if (lazy && (!cur || cur.indexOf('data:') === 0 || /placeholder|blank|spacer|loading/i.test(cur))) {
                    n.setAttribute('src', lazy);
                }
                if (n.hasAttribute('srcset')) n.removeAttribute('srcset');
                n.setAttribute('loading', 'eager');
            }
        });
    }

    function currentCards() {
        if (!state.container || !state.container.isConnected) return [];
        var out = [];
        var kids = state.container.children;
        for (var i = 0; i < kids.length; i++) {
            if (signatureOf(kids[i]) === state.signature && kids[i].querySelector('a[href], img')) out.push(kids[i]);
        }
        return out;
    }

    function setLabel(text) {
        if (button) button.textContent = text;
    }

    function idleLabel() {
        var n = currentCards().length;
        return L.random + (state.loaded ? ' · ' + n : '');
    }

    function sleep(ms) {
        return new Promise(function (r) { setTimeout(r, ms); });
    }

    function randomInt(n) {
        try {
            var buf = new Uint32Array(1);
            var limit = Math.floor(4294967296 / n) * n;
            do { crypto.getRandomValues(buf); } while (buf[0] >= limit);
            return buf[0] % n;
        } catch (e) { return Math.floor(Math.random() * n); }
    }

    function shuffle() {
        var container = state.container;
        var cards = currentCards();
        if (!container || cards.length < 2) return;
        // Powtórzone filmy (ten sam link) zostają na swoich miejscach i nie biorą udziału w losowaniu.
        var seen = new Set();
        var movable = [];
        cards.forEach(function (c) {
            var key = hrefOf(c);
            if (key && seen.has(key)) return;
            if (key) seen.add(key);
            movable.push(c);
        });
        if (movable.length < 2) return;
        var first = movable[0];
        var order = movable.slice();
        for (var i = order.length - 1; i > 0; i--) {
            var j = randomInt(i + 1);
            var t = order[i]; order[i] = order[j]; order[j] = t;
        }
        // Kolejne losowanie nie zaczyna od tego samego filmu, żeby było widać zmianę.
        if (state.shuffled && order[0] === first) {
            var k = 1 + randomInt(order.length - 1);
            var tmp = order[0]; order[0] = order[k]; order[k] = tmp;
        }
        state.shuffled = true;
        var cardSet = new Set(movable);
        var kids = Array.prototype.slice.call(container.children);
        var next = 0;
        var frag = document.createDocumentFragment();
        kids.forEach(function (k2) {
            frag.appendChild(cardSet.has(k2) ? order[next++] : k2);
        });
        container.appendChild(frag);
    }

    async function loadByPagination(start, guessed) {
        var seen = new Set(currentCards().map(function (c) { return hrefOf(c); }));
        var visited = new Set([location.href.split('#')[0]]);
        var url = start;
        var pages = 0;
        var okPages = 0;
        while (url && !state.cancel && pages < MAX_PAGES && currentCards().length < MAX_CARDS && !visited.has(url)) {
            visited.add(url);
            pages++;
            setLabel(L.loading + ' ' + pages + '/' + MAX_PAGES + ' · ' + currentCards().length);
            var doc = null;
            try {
                var res = await fetch(url, { credentials: 'include' });
                if (!res.ok) break;
                doc = new DOMParser().parseFromString(await res.text(), 'text/html');
            } catch (e) { break; }
            var found = detect(doc, state.signature);
            if (!found) break;
            var last = currentCards().pop();
            var added = [];
            found.cards.forEach(function (c) {
                var key = hrefOf(c, url);
                if (key && seen.has(key)) return;
                if (key) seen.add(key);
                var node = document.importNode(c, true);
                absolutize(node, url);
                added.push(node);
            });
            if (!added.length) break;
            okPages++;
            var anchor = last || state.container.lastElementChild;
            added.forEach(function (n) { anchor.after(n); anchor = n; });
            url = findNext(doc, url) || (guessed ? guessNext(url) : '');
        }
        return okPages;
    }

    function clickLoadMore() {
        var btns = document.querySelectorAll('button, a[role="button"], [class*="load-more" i], [class*="loadmore" i], [class*="show-more" i]');
        var limit = Math.min(btns.length, 200);
        for (var i = 0; i < limit; i++) {
            var b = btns[i];
            if (b === button || (state.container && state.container.contains(b))) continue;
            var text = (b.getAttribute('aria-label') || b.textContent || '').trim();
            var cls = String(b.className || '');
            if (!(LOAD_MORE.test(text) || /load-?more|show-?more/i.test(cls))) continue;
            if (b.getAttribute('href') && !/^#|^javascript:/i.test(b.getAttribute('href'))) continue;
            if (b.offsetParent === null || b.disabled) continue;
            try { b.click(); } catch (e) {}
            return;
        }
    }

    async function loadByScrolling() {
        var stale = 0;
        var rounds = 0;
        var prev = currentCards().length;
        while (!state.cancel && stale < 3 && rounds < MAX_PAGES * 3 && prev < MAX_CARDS) {
            rounds++;
            setLabel(L.loading + ' · ' + prev);
            window.scrollTo(0, document.documentElement.scrollHeight);
            clickLoadMore();
            await sleep(1100);
            var n = currentCards().length;
            if (n <= prev) stale++; else stale = 0;
            prev = n;
        }
        window.scrollTo(0, 0);
    }

    async function onTap() {
        if (state.busy) { state.cancel = true; return; }
        if (!state.container || !state.container.isConnected) { scan(); if (!state.container) return; }
        if (!state.loaded) {
            state.busy = true;
            state.cancel = false;
            try {
                var next = findNext(document, location.href);
                var guessed = false;
                if (!next) { next = guessNext(location.href, true); guessed = !!next; }
                var pages = next ? await loadByPagination(next, guessed) : 0;
                if (!pages && !state.cancel) await loadByScrolling();
            } catch (e) {}
            state.busy = false;
            state.loaded = true;
        }
        shuffle();
        watchList();
        setLabel(idleLabel());
        try {
            var first = currentCards()[0];
            if (first) first.scrollIntoView({ block: 'start' });
        } catch (e) {}
    }

    function ensureButton() {
        if (button && button.isConnected) return;
        button = document.createElement('div');
        button.setAttribute('data-clint-random-order', '1');
        button.style.cssText = 'position:fixed;left:12px;bottom:16px;z-index:2147483646;padding:9px 14px;' +
            'border-radius:20px;background:rgba(32,32,36,.88);color:#fff;font:600 14px/1.2 sans-serif;' +
            'box-shadow:0 2px 8px rgba(0,0,0,.4);touch-action:manipulation;user-select:none;-webkit-user-select:none;';
        var pressTimer = 0;
        var longPressed = false;
        button.addEventListener('touchstart', function () {
            longPressed = false;
            pressTimer = setTimeout(function () { longPressed = true; hideForSite(); }, 800);
        }, { passive: true });
        ['touchend', 'touchmove', 'touchcancel'].forEach(function (n) {
            button.addEventListener(n, function () { clearTimeout(pressTimer); }, { passive: true });
        });
        button.addEventListener('click', function (e) {
            e.preventDefault(); e.stopPropagation();
            if (longPressed) { longPressed = false; return; }
            onTap();
        }, true);
        (document.body || document.documentElement).appendChild(button);
        setLabel(idleLabel());
    }

    // Ukrywa przycisk do końca sesji karty na tym serwisie (trwałe wyjątki: Ustawienia → Przeglądarka).
    function hideForSite() {
        try { sessionStorage.setItem(HIDE_KEY, location.hostname); } catch (e) {}
        setLabel(L.hidden || '');
        state.off = true;
        stopObservers();
        setTimeout(function () { if (button && button.isConnected) button.remove(); }, 1400);
    }

    function stopObservers() {
        if (observer) { try { observer.disconnect(); } catch (e) {} observer = null; }
        if (listObserver) { try { listObserver.disconnect(); } catch (e) {} listObserver = null; }
        clearTimeout(scanTimer);
        scanTimer = 0;
    }

    // Po pierwszym wymieszaniu kafelki doładowane przez stronę (nieskończone przewijanie) zostają na końcu,
    // a nie mieszają się od nowa; odświeżamy tylko licznik.
    function watchList() {
        if (listObserver || !state.container) return;
        try {
            listObserver = new MutationObserver(function () {
                if (state.busy || !button) return;
                setLabel(idleLabel());
            });
            listObserver.observe(state.container, { childList: true });
        } catch (e) {}
    }

    function resetForNewPage() {
        state.loaded = false;
        state.container = null;
        state.signature = '';
        if (listObserver) { try { listObserver.disconnect(); } catch (e) {} listObserver = null; }
        if (button && button.isConnected) button.remove();
    }

    function scan() {
        scanTimer = 0;
        if (state.off || state.busy || !document.body || document.hidden) return;
        var key = location.href.split('#')[0];
        if (state.key !== key) { resetForNewPage(); state.key = key; }
        var found = detect(document, state.signature);
        if (!looksLikeVideoList(found) || (RESPECT_NATIVE && hasNativeRandom())) {
            if (button && button.isConnected) button.remove();
            state.container = null;
            return;
        }
        if (state.container !== found.container) {
            if (listObserver) { try { listObserver.disconnect(); } catch (e) {} listObserver = null; }
            state.loaded = false;
            state.container = found.container;
            state.signature = found.signature;
        }
        ensureButton();
        if (!state.busy) setLabel(idleLabel());
    }

    function schedule() {
        if (scanTimer || state.busy) return;
        scanTimer = setTimeout(scan, 1500);
    }

    function start() {
        schedule();
        try {
            observer = new MutationObserver(function (list) {
                for (var i = 0; i < list.length; i++) {
                    var t = list[i].target;
                    if (button && (t === button || button.contains(t))) continue;
                    if (list[i].addedNodes.length && list[i].addedNodes[0] === button) continue;
                    schedule();
                    return;
                }
            });
            observer.observe(document.body, { childList: true, subtree: true });
        } catch (e) {}
        // Strony SPA zmieniają adres bez przeładowania: wykryj listę od nowa.
        ['pushState', 'replaceState'].forEach(function (name) {
            var orig = history[name];
            if (typeof orig !== 'function') return;
            history[name] = function () {
                var r = orig.apply(this, arguments);
                if (!state.off) setTimeout(schedule, 300);
                return r;
            };
        });
        window.addEventListener('popstate', function () { if (!state.off) setTimeout(schedule, 300); });
        document.addEventListener('visibilitychange', function () { if (!document.hidden && !state.off) schedule(); });
        window.addEventListener('pagehide', stopObservers);
    }

    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start);
    else start();
})();
