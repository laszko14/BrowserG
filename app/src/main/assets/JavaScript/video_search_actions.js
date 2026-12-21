(function (action) {
    'use strict';
    // Wyszukiwarka wideo: działania w ukrytej karcie przy doładowywaniu kolejnych stron wyników.
    // Aplikacja ustawia window.__bgvsAct przed wykonaniem skryptu: 'overlays', 'more', 'scroll', 'lazy'.
    var MORE_TEXT = /^\s*(\+\s*)?(pokaż więcej|pokaz wiecej|załaduj więcej|zaladuj wiecej|wczytaj więcej|więcej wyników|wiecej wynikow|więcej filmów|więcej|load more|show more|more results|see more|view more|more videos|load more videos|mehr laden|mehr anzeigen|plus de résultats|voir plus|cargar más|ver más|carica altri|mostra altri|carregar mais|ещё|показать ещё|загрузить ещё)\s*(…|\.\.\.)?\s*$/i;
    var ACCEPT_TEXT = /^\s*(akceptuj(ę)?( wszystkie)?|zaakceptuj( wszystkie)?|zgadzam się|zgoda|przejdź do serwisu|rozumiem|ok|okay|got it|i agree|agree|accept( all)?( cookies)?|allow( all)?( cookies)?|alle akzeptieren|akzeptieren|tout accepter|accepter|aceptar( todo)?|accetta( tutto)?|aceitar( todos)?|принять( все)?|понятно)\s*[!.]?\s*$/i;
    var CONSENT = /(cookie|consent|gdpr|rodo|cmp|privacy|prywatn|onetrust|didomi|qc-cmp|truste|sp_message|fc-consent)/i;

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
        if (action === 'more') return more();
        if (action === 'scroll') return scroll();
        if (action === 'lazy') return lazy();
    } catch (e) {
        return { ok: false, error: String(e && e.message || e).slice(0, 120) };
    }
    return { ok: false };
})(window.__bgvsAct)
