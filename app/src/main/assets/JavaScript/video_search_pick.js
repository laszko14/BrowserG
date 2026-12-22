(function (kind) {
    'use strict';
    // „Wskaż na stronie”: następne dotknięcie nie otwiera linku, tylko mówi aplikacji, co wskazano.
    // Aplikacja ustawia window.__bgvsPickKind ('film', 'next', 'person', 'tag', 'studio', 'desc', '' = koniec) i odczytuje window.__bgvsPicked.
    var state = window.__bgvsPick;

    function clean(t) { return String(t || '').replace(/\s+/g, ' ').trim(); }
    function esc(s) { return window.CSS && CSS.escape ? CSS.escape(s) : s.replace(/[^\w-]/g, '\\$&'); }

    /** Klasy, które opisują rodzaj elementu, a nie ten jeden egzemplarz ani jego chwilowy stan. */
    function classes(el) {
        return (el.getAttribute('class') || '').split(/\s+/).filter(function (c) {
            return c && !/\d{2,}/.test(c) && !/^(active|current|hover|focus|selected|visited|first|last|odd|even|loaded|lazyloaded|is-.*|post-.*|status-.*|tag-.*|category-.*)$/i.test(c);
        }).slice(0, 4);
    }

    function own(el) {
        var cls = classes(el);
        return el.tagName.toLowerCase() + cls.map(function (c) { return '.' + esc(c); }).join('');
    }

    function count(sel) { try { return document.querySelectorAll(sel).length; } catch (e) { return 0; } }

    /** Kafelek filmu: najmniejszy przodek linku z miniaturą, który powtarza się na stronie i ma obok siebie podobne. */
    function film(target) {
        var link = target.closest('a[href]');
        var best = null;
        for (var el = link || target, d = 0; el && el !== document.body && d < 8; el = el.parentElement, d++) {
            if (!el.querySelector('img, video, [style*="background-image"], [data-bg]') && el.tagName !== 'IMG') continue;
            if (!el.querySelector('a[href]') && !el.matches('a[href]')) continue;
            var parent = el.parentElement;
            if (!parent) break;
            var same = Array.prototype.filter.call(parent.children, function (x) { return own(x) === own(el); }).length;
            if (same < 3) continue;
            // Sama nazwa znacznika to za mało: wtedy opis obejmuje też listę, w której leży.
            var up = parent.id && !/\d{2,}/.test(parent.id) ? '#' + esc(parent.id) : own(parent);
            var sel = classes(el).length ? own(el) : up + ' > ' + own(el);
            if (count(sel) > same * 4) sel = up + ' > ' + own(el);
            best = { sel: sel, count: count(sel) };
            break;
        }
        return best;
    }

    /** Przycisk albo link dalszych wyników: opis, który na tej stronie wskazuje dokładnie ten element albo pierwszy taki sam. */
    function next(target) {
        var el = target.closest('a, button, [role="button"], input[type="button"], input[type="submit"], [onclick], [data-parameters]') || target;
        var options = [];
        if (el.id && !/\d{2,}/.test(el.id)) options.push('#' + esc(el.id));
        if (el.getAttribute('rel')) options.push(el.tagName.toLowerCase() + '[rel="' + esc(el.getAttribute('rel')) + '"]');
        if (el.getAttribute('aria-label')) options.push(el.tagName.toLowerCase() + '[aria-label="' + el.getAttribute('aria-label').replace(/["\\]/g, '\\$&') + '"]');
        var parent = el.parentElement;
        if (classes(el).length) options.push(own(el));
        if (parent) options.push(own(parent) + ' > ' + own(el));
        if (parent && parent.parentElement) options.push(own(parent.parentElement) + ' > ' + own(parent) + ' > ' + own(el));
        if (parent && parent === el.parentNode && parent.lastElementChild === el) options.push(own(parent) + ' > ' + el.tagName.toLowerCase() + ':last-child');
        for (var i = 0; i < options.length; i++) if (count(options[i]) === 1) return { sel: options[i], count: 1 };
        for (var j = 0; j < options.length; j++) if (document.querySelector(options[j]) === el) return { sel: options[j], count: count(options[j]) };
        return null;
    }

    /** Opis na stronie filmu: najmniejszy blok z dłuższym tekstem, zapisany jako znacznik z klasami albo identyfikatorem. */
    function desc(target) {
        for (var el = target, d = 0; el && el !== document.body && d < 5; el = el.parentElement, d++) {
            if (!/^(div|p|section|article|span|td|dd)$/i.test(el.tagName) || clean(el.textContent).length < 30) continue;
            var sel = el.id && !/\d{2,}/.test(el.id) ? '#' + esc(el.id) : classes(el).length ? own(el) : '';
            if (sel && document.querySelector(sel) === el) return { sel: sel, count: 1 };
        }
        return null;
    }

    if (!state) {
        state = window.__bgvsPick = { kind: '', shown: [] };
        var pick = function (e) {
            if (!state.kind) return;
            e.preventDefault();
            e.stopImmediatePropagation();
            if (e.type !== 'click') return;
            var t = e.target.nodeType === 1 ? e.target : e.target.parentElement;
            var link = t && t.closest('a[href]');
            var made = !t ? null : state.kind === 'film' ? film(t) : state.kind === 'next' ? next(t) : state.kind === 'desc' ? desc(t) : link ? { sel: '', count: 1 } : null;
            state.shown.forEach(function (x) { x.style.outline = ''; });
            state.shown = [];
            if (made) {
                var marked = made.sel ? document.querySelectorAll(made.sel) : [link];
                for (var i = 0; i < marked.length && i < 200; i++) { marked[i].style.outline = '3px solid #4c8dff'; state.shown.push(marked[i]); }
            }
            window.__bgvsPicked = {
                kind: state.kind, ok: !!made, sel: made ? made.sel : '', count: made ? made.count : 0,
                href: link ? link.href : '', text: clean(link ? link.getAttribute('title') || link.textContent : t && t.textContent).slice(0, 80), url: location.href
            };
        };
        ['click', 'auxclick', 'mousedown', 'mouseup', 'pointerdown', 'pointerup'].forEach(function (name) { window.addEventListener(name, pick, true); });
    }
    if (state.kind !== kind) {
        state.kind = kind;
        window.__bgvsPicked = null;
        state.shown.forEach(function (x) { x.style.outline = ''; });
        state.shown = [];
    }
    return { picked: window.__bgvsPicked || null };
})(window.__bgvsPickKind || '')
