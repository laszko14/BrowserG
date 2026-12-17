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

    var button = null;
    var state = { container: null, signature: '', busy: false, cancel: false, loaded: false, key: '' };
    var scanTimer = 0;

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
        var imgs = doc.querySelectorAll('img');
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
                if (c.querySelectorAll('img').length > 3) return;
                cards.push(c);
            });
            if (cards.length < MIN_CARDS) return;
            if (!best || cards.length > best.cards.length) {
                best = { container: parent, signature: sig, cards: cards };
            }
        });
        return best;
    }

    function looksLikeVideoList(found) {
        if (!found) return false;
        if (found.container.closest('nav, header, footer')) return false;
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

    function absolutize(card, base) {
        var attrs = ['href', 'src', 'data-src', 'data-original', 'data-lazy-src', 'poster'];
        var nodes = card.querySelectorAll('a[href], img, source, video');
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

    function shuffle() {
        var container = state.container;
        var cards = currentCards();
        if (!container || cards.length < 2) return;
        var order = cards.slice();
        for (var i = order.length - 1; i > 0; i--) {
            var j = Math.floor(Math.random() * (i + 1));
            var t = order[i]; order[i] = order[j]; order[j] = t;
        }
        var cardSet = new Set(cards);
        var kids = Array.prototype.slice.call(container.children);
        var next = 0;
        var frag = document.createDocumentFragment();
        kids.forEach(function (k) {
            frag.appendChild(cardSet.has(k) ? order[next++] : k);
        });
        container.appendChild(frag);
    }

    async function loadByPagination(start) {
        var seen = new Set(currentCards().map(function (c) { return hrefOf(c); }));
        var visited = new Set([location.href.split('#')[0]]);
        var url = start;
        var pages = 0;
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
            var anchor = last || state.container.lastElementChild;
            added.forEach(function (n) { anchor.after(n); anchor = n; });
            url = findNext(doc, url);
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
                if (next) await loadByPagination(next);
                else await loadByScrolling();
            } catch (e) {}
            state.busy = false;
            state.loaded = true;
        }
        shuffle();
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
        button.addEventListener('click', function (e) { e.preventDefault(); e.stopPropagation(); onTap(); }, true);
        (document.body || document.documentElement).appendChild(button);
        setLabel(idleLabel());
    }

    function scan() {
        scanTimer = 0;
        if (state.busy || !document.body) return;
        var found = detect(document, state.signature);
        if (!looksLikeVideoList(found)) {
            if (button && button.isConnected) button.remove();
            state.container = null;
            return;
        }
        var key = location.href.split('#')[0];
        if (state.container !== found.container || state.key !== key) {
            if (state.key !== key) state.loaded = false;
            state.container = found.container;
            state.signature = found.signature;
            state.key = key;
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
            new MutationObserver(function (list) {
                for (var i = 0; i < list.length; i++) {
                    var t = list[i].target;
                    if (button && (t === button || button.contains(t))) continue;
                    if (list[i].addedNodes.length && list[i].addedNodes[0] === button) continue;
                    schedule();
                    return;
                }
            }).observe(document.body, { childList: true, subtree: true });
        } catch (e) {}
    }

    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', start);
    else start();
})();
