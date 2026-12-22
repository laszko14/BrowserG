(function (action) {
    'use strict';
    // Wyszukiwarka wideo: działania w ukrytej karcie przy doładowywaniu kolejnych stron wyników.
    // Aplikacja ustawia window.__bgvsAct przed wykonaniem skryptu: 'overlays', 'more', 'scroll', 'lazy'.
    var MORE_TEXT = /^\s*(\+\s*)?(pokaż więcej|pokaz wiecej|załaduj więcej|zaladuj wiecej|wczytaj więcej|więcej wyników|wiecej wynikow|więcej filmów|więcej|load more|show more|more results|see more|view more|more videos|load more videos|mehr laden|mehr anzeigen|plus de résultats|voir plus|cargar más|ver más|carica altri|mostra altri|carregar mais|ещё|показать ещё|загрузить ещё)\s*(…|\.\.\.)?\s*$/i;
    var ACCEPT_TEXT = /^\s*(akceptuj(ę)?( wszystkie)?|zaakceptuj( wszystkie)?|zgadzam się|zgoda|przejdź do serwisu|rozumiem|ok|okay|got it|i agree|agree|accept( all)?( cookies)?|allow( all)?( cookies)?|alle akzeptieren|akzeptieren|tout accepter|accepter|aceptar( todo)?|accetta( tutto)?|aceitar( todos)?|принять( все)?|понятно)\s*[!.]?\s*$/i;
    var CONSENT = /(cookie|consent|gdpr|rodo|cmp|privacy|prywatn|onetrust|didomi|qc-cmp|truste|sp_message|fc-consent)/i;

    var NONE_TEXT = /(no results|no matches|nothing found|nothing matched|no videos (were )?found|\b0 results|brak wyników|brak wynikow|nie znaleziono|nic nie znaleziono|keine ergebnisse|aucun résultat|sin resultados|no se encontraron|nessun risultato|nenhum resultado|ничего не найдено)/i;
    var AGE = /(are you (at least |over )?18|i am (at least |over )?18|i'm (at least |over )?18|(over|under) (the age of )?18|18 years (of age|old)|18 or older|age verification|verify (that )?you(r age| are)|weryfikacja wieku|potwierdź (swój |że masz )?(wiek|ukończone|18)|(mam|masz) (ukończone |skończone )?18|ukończ\S* 18|(jestem|jesteś) pełnoletni|osób pełnoletnich|volljährig|über 18|(plus de|moins de) 18 ans|mayor(es)? de (18|edad)|maggiorenn|maiores? de 18|(есть|исполнилось) 18)/i;
    var ENTER_TEXT = /^\s*(enter( site)?|yes\b.*|i agree|agree|continue|i am.*18.*|i'm.*18.*|over 18|18\+|tak\b.*|wejdź.*|wchodzę|mam (ukończone )?18.*|jestem pełnoletni.*|potwierdzam|ja\b.*|oui\b.*|entrer|s[ií]\b.*|entrar|entra|да\b.*|войти)\s*$/i;
    var COOKIE_TEXT = /(cookie|consent|gdpr|rodo|zgod[aęy]|ciasteczk|datenschutz|confidentialité)/i;

    function clean(t) { return String(t || '').replace(/\s+/g, ' ').trim(); }

    function visible(el) {
        if (!el || !el.getClientRects || el.getClientRects().length === 0) return false;
        var st = getComputedStyle(el);
        return st.visibility !== 'hidden' && st.display !== 'none' && st.pointerEvents !== 'none';
    }

    function disabled(el) {
        return el.disabled || el.getAttribute('aria-disabled') === 'true' || /(^|\s|-)disabled(\s|$)/i.test(el.getAttribute('class') || '');
    }

    function labelOf(el) {
        return clean(el.tagName === 'INPUT' ? el.value : (el.textContent || el.getAttribute('aria-label') || ''));
    }

    function click(el) {
        try { el.scrollIntoView({ block: 'center' }); } catch (e) {}
        try {
            ['pointerdown', 'mousedown', 'pointerup', 'mouseup'].forEach(function (type) {
                el.dispatchEvent(new MouseEvent(type, { bubbles: true, cancelable: true, view: window }));
            });
        } catch (e) {}
        el.click();
    }

    function ancestorMatches(el, re, depth) {
        for (var p = el, d = 0; p && d < depth; p = p.parentElement, d++) {
            var s = (p.getAttribute && ((p.getAttribute('class') || '') + ' ' + (p.id || '') + ' ' + (p.getAttribute('aria-label') || ''))) || '';
            if (re.test(s)) return true;
        }
        return false;
    }

    // Rodzaj okna, które zasłania stronę: „age” (pytanie o wiek), „consent” (zgoda na dane) albo nic.
    function gateOf(el) {
        var text = clean(el.innerText || el.textContent).slice(0, 3000);
        if (AGE.test(text)) return 'age';
        if (COOKIE_TEXT.test(text) || CONSENT.test((el.getAttribute('class') || '') + ' ' + (el.id || ''))) return 'consent';
        return '';
    }

    // Dlaczego strona nie pokazuje wyników: okno widoczne teraz, usunięte wcześniej przez overlays() albo cała strona
    // będąca pytaniem o wiek (krótki tekst i przycisk wejścia). Samo „18+” w stopce niczego nie oznacza.
    function gate() {
        var kind = '';
        var boxes = document.querySelectorAll('[role="dialog"], [role="alertdialog"], [aria-modal="true"], dialog[open]');
        for (var i = 0; i < boxes.length && kind !== 'age'; i++) if (visible(boxes[i])) kind = gateOf(boxes[i]) || kind;
        var text = (document.body && document.body.innerText || '');
        if (kind !== 'age' && text.length < 3000 && AGE.test(text)) {
            var buttons = document.querySelectorAll('button, a, [role="button"], input[type="button"], input[type="submit"]');
            for (var j = 0; j < buttons.length && j < 300; j++) {
                if (ENTER_TEXT.test(labelOf(buttons[j])) && visible(buttons[j])) { kind = 'age'; break; }
            }
        }
        if (kind !== 'age' && window.__bgvsGate) kind = window.__bgvsGate;
        return { ok: true, gate: kind, none: NONE_TEXT.test(text.slice(0, 20000)), text: text.length };
    }

    // Okienka zgody na cookies i nakładki, które zasłaniają stronę lub blokują przewijanie.
    function overlays() {
        var clicked = 0;
        var removed = 0;
        var buttons = document.querySelectorAll('button, a, [role="button"], input[type="button"], input[type="submit"]');
        for (var i = 0; i < buttons.length && i < 3000; i++) {
            var b = buttons[i];
            var text = labelOf(b);
            if (text.length > 40 || !ACCEPT_TEXT.test(text) || !visible(b)) continue;
            if (!ancestorMatches(b, CONSENT, 8) && !/cookie|consent|zgod/i.test(text)) continue;
            try { b.click(); clicked++; } catch (e) {}
            if (clicked >= 2) break;
        }
        var vw = window.innerWidth;
        var vh = window.innerHeight;
        var all = document.querySelectorAll('body *');
        for (var j = 0; j < all.length && j < 6000; j++) {
            var el = all[j];
            var st = getComputedStyle(el);
            if (st.position !== 'fixed' && st.position !== 'sticky') continue;
            var z = parseInt(st.zIndex, 10) || 0;
            var r = el.getBoundingClientRect();
            var big = r.width >= vw * 0.8 && r.height >= vh * 0.5;
            var consent = CONSENT.test((el.getAttribute('class') || '') + ' ' + (el.id || ''));
            if ((big && z >= 10) || (consent && r.height >= 60)) {
                // Lista wyników nigdy nie jest usuwana: nakładka z wieloma linkami to raczej treść strony.
                if (el.querySelectorAll('a[href]').length > 25) continue;
                if (big) { var g = gateOf(el); if (g && window.__bgvsGate !== 'age') window.__bgvsGate = g; }
                el.remove();
                removed++;
            }
        }
        [document.documentElement, document.body].forEach(function (n) {
            if (!n) return;
            if (getComputedStyle(n).overflowY === 'hidden') n.style.setProperty('overflow', 'auto', 'important');
            if (getComputedStyle(n).position === 'fixed') n.style.setProperty('position', 'static', 'important');
        });
        return { ok: clicked + removed > 0, clicked: clicked, removed: removed };
    }

    function more() {
        var nodes = document.querySelectorAll('button, a, [role="button"], input[type="button"], input[type="submit"], [onclick], [class*="more" i]');
        var best = null;
        for (var i = 0; i < nodes.length && i < 3000; i++) {
            var el = nodes[i];
            var text = labelOf(el);
            if (text.length > 40 || !MORE_TEXT.test(text)) continue;
            if (disabled(el) || !visible(el)) continue;
            if (el.closest('header, footer, [class*="comment" i]')) continue;
            // Najbardziej wewnętrzny pasujący element (np. button, a nie jego opakowanie).
            best = el;
            if (el.tagName === 'BUTTON' || el.tagName === 'A' || el.tagName === 'INPUT') break;
        }
        // Przycisk wskazany przez użytkownika jest pewniejszy niż rozpoznany po napisie.
        var hint = window.__bgvsHint;
        try {
            var own = hint && hint.next ? document.querySelector(hint.next) : null;
            if (own && !disabled(own) && visible(own)) best = own;
        } catch (e) {}
        if (!best) return { ok: false };
        click(best);
        return { ok: true, label: labelOf(best).slice(0, 40) };
    }

    function scrollables() {
        var list = [];
        var all = document.querySelectorAll('main, [role="main"], div, section, ul');
        for (var i = 0; i < all.length && i < 4000; i++) {
            var el = all[i];
            if (el.scrollHeight <= el.clientHeight + 80 || el.clientHeight < 200) continue;
            var oy = getComputedStyle(el).overflowY;
            if (oy === 'auto' || oy === 'scroll') list.push(el);
        }
        list.sort(function (a, b) { return b.scrollHeight - a.scrollHeight; });
        return list.slice(0, 2);
    }

    function scroll() {
        var root = document.scrollingElement || document.documentElement;
        var before = root.scrollHeight;
        // Najpierw lekko w górę, potem na sam dół: strażnik doładowania musi na nowo wejść w widok.
        window.scrollTo(0, Math.max(0, root.scrollHeight - window.innerHeight * 2));
        window.scrollTo(0, root.scrollHeight);
        scrollables().forEach(function (el) { el.scrollTop = el.scrollHeight; });
        try {
            window.dispatchEvent(new Event('scroll'));
            document.dispatchEvent(new Event('scroll'));
        } catch (e) {}
        return { ok: true, h: before };
    }

    // Pobranie strony w tle (te same ciasteczka), bez przeładowania karty; wynik odczytuje aplikacja osobnym skryptem.
    function startFetch(url) {
        if (!url || typeof fetch !== 'function') return { ok: false };
        var F = window.__bgvsF = window.__bgvsF || {};
        var id = 'f' + Date.now().toString(36) + Math.random().toString(36).slice(2, 6);
        var st = F[id] = { s: 'pending', url: url };
        var ctl = typeof AbortController !== 'undefined' ? new AbortController() : null;
        if (ctl) setTimeout(function () { try { ctl.abort(); } catch (e) {} }, 20000);
        var headers = /[?&]mode=async/.test(url) ? { 'X-Requested-With': 'XMLHttpRequest' } : {};
        fetch(url, { credentials: 'include', redirect: 'follow', headers: headers, signal: ctl ? ctl.signal : undefined })
            .then(function (r) {
                st.code = r.status; st.ra = r.headers.get('retry-after') || ''; st.cf = /challenge/i.test(r.headers.get('cf-mitigated') || ''); st.url = r.url || url; return r.text(); })
            .then(function (t) { st.html = t; st.s = 'done'; })
            .catch(function (e) { st.s = 'error'; st.err = String(e && e.message || e).slice(0, 80); });
        return { ok: true, id: id };
    }

    // Śledzenie ruchu sieci w ukrytej karcie: trwające zapytania skryptów i opuszczanie strony. Dzięki temu aplikacja wie,
    // że po kliknięciu lub przewinięciu nic się nie dzieje, i nie czeka do końca limitu.
    function track() {
        if (window.__bgvsNet) return;
        var net = window.__bgvsNet = { pending: 0, leaving: false };
        try { performance.setResourceTimingBufferSize(5000); } catch (e) {}
        try { window.addEventListener('beforeunload', function () { net.leaving = true; }); } catch (e) {}
        try {
            var send = XMLHttpRequest.prototype.send;
            XMLHttpRequest.prototype.send = function () {
                var xhr = this;
                net.pending++;
                xhr.addEventListener('loadend', function () { net.pending--; }, { once: true });
                try { return send.apply(xhr, arguments); } catch (e) { net.pending--; throw e; }
            };
        } catch (e) {}
        try {
            var original = window.fetch;
            if (typeof original === 'function') window.fetch = function () {
                net.pending++;
                var done = function () { net.pending--; };
                var p;
                try { p = original.apply(window, arguments); } catch (e) { done(); throw e; }
                p.then(done, done);
                return p;
            };
        } catch (e) {}
    }

    // Stan strony przy klikaniu i czekaniu: adres (do porównania), końcówka #, liczba zasobów sieciowych, trwające zapytania.
    function state() {
        var res = 0;
        try { res = performance.getEntriesByType('resource').length; } catch (e) {}
        var net = window.__bgvsNet || { pending: 0, leaving: false };
        return {
            ok: true, url: location.href.split('#')[0], hash: location.hash.length, res: res,
            doc: window.__bgvsDoc || '', mut: window.__bgvsMut, quiet: Date.now() - (window.__bgvsMut || 0),
            busy: net.leaving || net.pending > 0 || document.readyState !== 'complete'
        };
    }

    // Element, na który strona może zareagować: link, przycisk albo coś z obsługą kliknięcia (kursor „łapka”).
    function clickable(el) {
        if (!el || !visible(el)) return false;
        if (el.matches('a[href], a[data-parameters], button, [role="button"], [data-parameters], [onclick]')) return true;
        return getComputedStyle(el).cursor === 'pointer';
    }

    // Paginacja skryptem (adres się nie zmienia): klika w bloku paginacji numer [n] albo „Następna”.
    function page(n) {
        var boxes = document.querySelectorAll('[class*="pag" i], [id*="pag" i], nav, [role="navigation"]');
        var target = null, nextEl = null;
        for (var i = 0; i < boxes.length && !target; i++) {
            if (!visible(boxes[i])) continue;
            var els = boxes[i].querySelectorAll('a, button, [role="button"], [data-parameters], li, span');
            for (var j = 0; j < els.length; j++) {
                var el = els[j];
                if (disabled(el)) continue;
                var t = clean(el.textContent);
                if (t === String(n)) {
                    // Najgłębszy klikalny element z tym numerem (link w li, a nie samo li).
                    var inner = el.querySelector('a, button, [role="button"], [data-parameters]');
                    var hit = inner && clean(inner.textContent) === t ? inner : el;
                    if (!clickable(hit)) continue;
                    target = hit;
                    break;
                }
                var label = clean(el.getAttribute('aria-label') || el.getAttribute('title') || t);
                var cls = String(el.getAttribute('class') || '');
                if (!nextEl && (/^(next|następna|nastepna|dalej|›|»|>|→)( page| strona)?$/i.test(label) || /(^|\s|-|_)next(\s|-|_|$)/i.test(cls))) {
                    // Na ostatniej stronie „Następna” bywa ukryta albo jest samym napisem: takiej nie klikamy.
                    var cand = el.querySelector('a, button, [role="button"], [data-parameters]') || el;
                    if (clickable(cand) && !disabled(cand)) nextEl = cand;
                }
            }
        }
        var el2 = target || nextEl;
        if (!el2) return { ok: false };
        click(el2);
        return { ok: true, label: clean(el2.textContent).slice(0, 12), by: target ? 'number' : 'next', tag: el2.tagName.toLowerCase() };
    }

    // Nazwa strony w krótkich napisach do logu zamieniana na [site] (host, og:site_name, końcówka tytułu).
    function siteMask() {
        var words = [];
        location.hostname.split('.').forEach(function (p) { if (p.length >= 4 && p !== 'www') words.push(p.toLowerCase()); });
        var og = document.querySelector('meta[property="og:site_name"]');
        if (og && og.getAttribute('content')) words.push(og.getAttribute('content'));
        var parts = (document.title || '').split(/\s[|\-–—:]\s/);
        if (parts.length > 1) words.push(parts[parts.length - 1]);
        var keys = words.map(function (w) { return String(w).toLowerCase().replace(/[^a-z0-9\u00c0-\u024f]/g, ''); }).filter(function (w) { return w.length >= 4; });
        return function (text) {
            var flat = String(text || '').toLowerCase().replace(/[^a-z0-9\u00c0-\u024f]/g, '');
            for (var i = 0; i < keys.length; i++) if (flat.indexOf(keys[i]) >= 0 || (flat.length >= 4 && keys[i].indexOf(flat) >= 0)) return '[site]';
            return text;
        };
    }

    // Przewijanie krokami: najpierw kilka ekranów nad dół strony, potem po jednym ekranie ze zdarzeniami kółka i dotyku.
    function rewind() {
        var root = document.scrollingElement || document.documentElement;
        window.__bgvsH0 = root.scrollHeight;
        window.scrollTo(0, Math.max(0, root.scrollHeight - window.innerHeight * 4));
        return { ok: true, h: root.scrollHeight };
    }

    function step() {
        var root = document.scrollingElement || document.documentElement;
        var dy = Math.max(300, Math.round(window.innerHeight * 0.8));
        window.scrollBy(0, dy);
        scrollables().forEach(function (el) { el.scrollTop = el.scrollTop + dy; });
        var x = Math.round(window.innerWidth / 2), y = Math.round(window.innerHeight / 2);
        var target = document.elementFromPoint(x, y) || document.body;
        try { target.dispatchEvent(new WheelEvent('wheel', { deltaY: dy, clientX: x, clientY: y, bubbles: true, cancelable: true })); } catch (e) {}
        try {
            var t0 = new Touch({ identifier: 1, target: target, clientX: x, clientY: y + 150 });
            var t1 = new Touch({ identifier: 1, target: target, clientX: x, clientY: y - 150 });
            target.dispatchEvent(new TouchEvent('touchstart', { touches: [t0], changedTouches: [t0], bubbles: true, cancelable: true }));
            target.dispatchEvent(new TouchEvent('touchmove', { touches: [t1], changedTouches: [t1], bubbles: true, cancelable: true }));
            target.dispatchEvent(new TouchEvent('touchend', { touches: [], changedTouches: [t1], bubbles: true, cancelable: true }));
        } catch (e) {}
        try {
            window.dispatchEvent(new Event('scroll'));
            document.dispatchEvent(new Event('scroll'));
        } catch (e) {}
        return { ok: true, h: root.scrollHeight, y: Math.round(window.scrollY) };
    }

    // Diagnostyka dołu strony: bez adresów, tylko liczby, znaczniki i krótkie napisy klikalnych elementów.
    function diag() {
        var root = document.scrollingElement || document.documentElement;
        var sentinel = document.querySelectorAll('[class*="sentinel" i], [id*="sentinel" i], [class*="infinite" i], [id*="infinite" i], [class*="loader" i], [class*="spinner" i], [class*="load-more" i], [data-page], [data-next]').length;
        var num2 = 0;
        var anchors = document.querySelectorAll('a[href]');
        for (var i = 0; i < anchors.length && i < 5000; i++) {
            var t = (anchors[i].textContent || '').trim();
            var h = anchors[i].getAttribute('href') || '';
            if (t === '2' || /[?&](page|p|pg|start|offset|from)=2\b|\/page\/2\b|\/2\/?(\?|$)/i.test(h)) num2++;
        }
        var tail = [];
        var mask = siteMask();
        var nodes = document.querySelectorAll('a, button, [role="button"], [onclick]');
        var limit = root.scrollHeight * 0.65;
        for (var j = 0; j < nodes.length && tail.length < 8; j++) {
            var el = nodes[j];
            var r = el.getBoundingClientRect();
            var top = r.top + window.scrollY;
            if (top < limit || r.width === 0 || r.height === 0) continue;
            var label = mask((el.textContent || el.getAttribute('aria-label') || '').replace(/\s+/g, ' ').trim().slice(0, 24));
            var cls = String(el.className && el.className.baseVal !== undefined ? el.className.baseVal : el.className || '').replace(/\s+/g, '.').slice(0, 30);
            if (!label && !cls) continue;
            tail.push(el.tagName.toLowerCase() + (cls ? '.' + cls : '') + (label ? ':' + label : ''));
        }
        return {
            ok: true, h: root.scrollHeight, vh: window.innerHeight, y: Math.round(window.scrollY),
            grew: window.__bgvsH0 ? root.scrollHeight - window.__bgvsH0 : 0,
            sentinel: sentinel, num2: num2, scrollers: scrollables().length, tail: tail,
            total: (function () {
                // Licznik wyników na stronie („1 234 results”), tylko liczba.
                var m = /(\d[\d,. ]{0,9})\s*(results|videos|wyników|wynikow|filmów|filmow|treffer|résultats|resultados)\b/i.exec((document.body && document.body.innerText || '').slice(0, 30000));
                return m ? m[1].replace(/[^\d]/g, '') : '';
            })()
        };
    }

    // Opis strony do logu: język, silnik, biblioteki, liczniki elementów, nakładki, typowe kafelki i paginacja (bez adresów).
    function probe() {
        var html = document.documentElement;
        var gen = document.querySelector('meta[name="generator"]');
        var fw = [];
        if (window.__NEXT_DATA__ || document.getElementById('__next')) fw.push('next');
        if (window.__NUXT__ || document.getElementById('__nuxt')) fw.push('nuxt');
        if (document.querySelector('[data-reactroot], #root, #app') ) fw.push('spa-root');
        if (window.Vue || document.querySelector('[data-v-app]')) fw.push('vue');
        if (window.angular || document.querySelector('[ng-version]')) fw.push('angular');
        if (window.jQuery) fw.push('jquery');
        if (document.querySelector('link[href*="wp-content" i], script[src*="wp-content" i]')) fw.push('wordpress');
        var text = (document.body && document.body.innerText || '').slice(0, 20000);
        var fixed = 0;
        var all = document.querySelectorAll('body *');
        for (var i = 0; i < all.length && i < 4000; i++) {
            var st = getComputedStyle(all[i]);
            if ((st.position === 'fixed' || st.position === 'sticky') && all[i].offsetHeight > window.innerHeight * 0.3) fixed++;
        }
        // Najczęstsze klasy elementów wyglądających na kafelki filmów.
        var counts = {};
        var tiles = document.querySelectorAll('article, li, div[class*="thumb" i], div[class*="card" i], div[class*="item" i], div[class*="video" i]');
        for (var j = 0; j < tiles.length && j < 4000; j++) {
            if (!tiles[j].querySelector('img') || !tiles[j].querySelector('a[href]')) continue;
            var cls = String(tiles[j].className || '').trim().split(/\s+/)[0] || '';
            var key = tiles[j].tagName.toLowerCase() + (cls ? '.' + cls.slice(0, 24) : '');
            counts[key] = (counts[key] || 0) + 1;
        }
        var cards = Object.keys(counts).sort(function (a, b) { return counts[b] - counts[a]; }).slice(0, 4)
            .map(function (k) { return k + 'x' + counts[k]; }).join(',');
        // Paginacja: elementy z „pag” w klasie lub nawigacja, ich liczba linków i napisy (cyfry, strzałki, krótkie słowa).
        var paging = [];
        var mask = siteMask();
        var pags = document.querySelectorAll('[class*="pag" i], [id*="pag" i], nav, [role="navigation"], [class*="more" i], [class*="next" i]');
        for (var k = 0; k < pags.length && paging.length < 6; k++) {
            var el = pags[k];
            if (!el.offsetParent && el.tagName !== 'NAV') continue;
            var links = el.querySelectorAll('a, button');
            var labels = [];
            for (var m = 0; m < links.length && labels.length < 8; m++) {
                var t = (links[m].textContent || links[m].getAttribute('aria-label') || '').replace(/\s+/g, ' ').trim().slice(0, 12);
                if (t) labels.push(mask(t));
            }
            var c2 = String(el.className && el.className.baseVal !== undefined ? el.className.baseVal : el.className || '').trim().split(/\s+/)[0] || '';
            paging.push(el.tagName.toLowerCase() + (c2 ? '.' + c2.slice(0, 20) : '') + '[' + links.length + ':' + labels.join('|') + ']');
        }
        // Budowa linku numeru „2” w paginacji: nazwy atrybutów i rodzaj href (bez wartości), żeby wiedzieć, jak przechodzi dalej.
        var two = null;
        var cand = document.querySelectorAll('[class*="pag" i] a, [class*="pag" i] button, [class*="pag" i] [data-parameters], nav a');
        for (var q = 0; q < cand.length && !two; q++) if (clean(cand[q].textContent) === '2') two = cand[q];
        if (two) {
            var h = two.getAttribute('href');
            var kind = h == null ? 'none' : /^\s*#/.test(h) ? 'hash' : /^\s*javascript:/i.test(h) ? 'js' : /[?&][^=]+=2\b/.test(h) ? 'param' : /\/2\/?$|\/2\//.test(h) ? 'path' : 'other';
            var names = [];
            for (var r = 0; r < two.attributes.length && names.length < 12; r++) names.push(two.attributes[r].name);
            paging.push('two:' + two.tagName.toLowerCase() + '{href=' + kind + ';' + names.join(',') + '}');
        }
        return {
            ok: true, lang: html.getAttribute('lang') || '', gen: gen ? gen.getAttribute('content') || '' : '', fw: fw.join('+'),
            vw: window.innerWidth, dpr: String(window.devicePixelRatio || 1), iframes: document.querySelectorAll('iframe').length,
            videos: document.querySelectorAll('video').length, forms: document.forms.length,
            inputs: document.querySelectorAll('input[type="search"], input[name*="q" i], input[name="s"]').length,
            none: NONE_TEXT.test(text),
            age: /(i am 18|i'm 18|over 18|18\+|mam 18|jestem pełnoletni|enter the site|wejdź na stronę)/i.test(text.slice(0, 4000)),
            fixed: fixed, cards: cards, paging: paging.join(' ') || '-'
        };
    }

    // Leniwe miniatury: wymuszenie ładowania i przewinięcie strony krokami, żeby skrypty strony podmieniły adresy obrazków.
    function lazy() {
        var imgs = document.images;
        for (var i = 0; i < imgs.length && i < 3000; i++) if (imgs[i].loading === 'lazy') imgs[i].loading = 'eager';
        var root = document.scrollingElement || document.documentElement;
        var start = root.scrollTop;
        var y = 0;
        var timer = setInterval(function () {
            y += Math.max(300, window.innerHeight * 0.9);
            window.scrollTo(0, y);
            if (y >= root.scrollHeight) {
                clearInterval(timer);
                window.scrollTo(0, start);
            }
        }, 80);
        setTimeout(function () { clearInterval(timer); }, 3000);
        return { ok: true };
    }

    try {
        if (action === 'overlays') return overlays();
        if (action === 'more' || action === 'scroll' || /^page:/.test(action)) track();
        if (action === 'more') return more();
        if (action === 'scroll') return scroll();
        if (action === 'lazy') return lazy();
        if (action === 'rewind') return rewind();
        if (action === 'step') return step();
        if (action === 'diag') return diag();
        if (action === 'probe') return probe();
        if (action === 'gate') return gate();
        if (action === 'fetch') return startFetch(String(window.__bgvsArg || ''));
        if (action === 'state') return state();
        if (/^page:\d+$/.test(action)) return page(parseInt(action.slice(5), 10));
    } catch (e) {
        return { ok: false, error: String(e && e.message || e).slice(0, 120) };
    }
    return { ok: false };
})(window.__bgvsAct)
