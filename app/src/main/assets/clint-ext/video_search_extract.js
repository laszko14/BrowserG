// Czytany w dwóch miejscach: aplikacja wykonuje go w karcie, a tło rozszerzenia na dokumencie z DOMParser (LightReader).
// Pierwsza linia kodu i ostatnia muszą zostać w tej postaci: VideoSearchEngine i testy wycinają samą funkcję.
var bgvsExtract = function (document, location, window, getComputedStyle) {
    'use strict';
    // Wyszukiwarka wideo: odczyt listy wyników z bieżącej strony (miniatura, tytuł, link, czas trwania).
    // Skrypt jest wykonywany na żądanie przez ClintWebView.evaluateJavascript i zwraca obiekt (serializowany do JSON).
    var MAX_ITEMS = 600;
    var MAX_THUMBS = 3000;
    var THUMB = 'img, video[poster], [style*="background-image"], [data-bg], [data-background-image]';
    var EXCLUDE = 'nav, header, footer, aside, [role="navigation"], [role="complementary"], [id*="comment" i], [class*="comment" i], [class*="sidebar" i], [id*="sidebar" i]';
    var AD_RE = /(^|[\s_-])(ad|ads|adv|advert|advertisement|banner|sponsor|sponsored|promo|adsbygoogle)([\s_-]|$)/i;
    var BAD_IMG = /(logo|sprite|icon|avatar|favicon|emoji|spacer|blank|pixel|badge|flag)[^/]*\.(png|jpe?g|gif|svg|webp)|\.(svg|mp4|webm|m4v|mov)(\?|#|$)/i;
    // Ruchomy podgląd na kafelku: nazwy atrybutów, w których strony go trzymają, i liczba zapamiętanych klatek.
    var PREVIEW_NAME = /preview|trailer|teaser|mediabook|rollover|hover|animat|gif/i;
    var VIDEO_FILE = /\.(mp4|webm|m4v|mov)(\?|#|$)/i;
    var MAX_FRAMES = 8;
    var NEXT_TEXT = /^\s*(next|next page|następna|nastepna|następna strona|nastepna strona|dalej|starsze|older|weiter|nächste|suivant|siguiente|successivo|próxima|далее|следующая|»|›|>|>>|→|⟩|❯)\s*$/i;
    var MORE_TEXT = /^\s*(\+\s*)?(pokaż więcej|pokaz wiecej|załaduj więcej|zaladuj wiecej|wczytaj więcej|więcej wyników|wiecej wynikow|więcej filmów|więcej|load more|show more|more results|see more|view more|more videos|load more videos|mehr laden|mehr anzeigen|plus de résultats|voir plus|cargar más|ver más|carica altri|mostra altri|carregar mais|ещё|показать ещё|загрузить ещё)\s*(…|\.\.\.)?\s*$/i;
    var NONE_TEXT = /(no results|no matches|nothing found|nothing matched|no videos (were )?found|\b0 results|brak wyników|brak wynikow|nie znaleziono|keine ergebnisse|aucun résultat|sin resultados|no se encontraron|nessun risultato|nenhum resultado|ничего не найдено)/i;
    var PAGER = /(pagination|paginat|pager|paging|page-numbers|pagenav|page-nav|pages|stronicow)/i;
    // Nazwy działów w adresach i klasach: osoby, tagi, kategorie, wytwórnie i kanały (bywają wytwórniami). Muszą odpowiadać VideoSearchSections.kt.
    var PERSON_SECTION = /^(actors?|actress(es)?|pornstars?|models?|performers?|casts?|stars?|modelki|modelka|aktorki|aktorka|aktorzy|gwiazdy)$/i;
    var TAG_SECTION = /^(tags?|tagi)$/i;
    var CATEGORY_SECTION = /^(categor(y|ies)|genres?|kategori[ae]|gatunki)$/i;
    var STUDIO_SECTION = /^(studios?|studia|wytw[oó]rni[ae]|productions?|producers?|labels?|networks?|paysites?|brands?)$/i;
    var CHANNEL_SECTION = /^(channels?|kana[lł]y|sites?)$/i;
    var CLOCK = /(?:^|[^\d:])((?:\d{1,2}:)?\d{1,2}:\d{2})(?!\d|:)/;

    // Data dodania na kafelku. Aplikacja sama ją czyta (FilmDates.kt), tu wystarczy znaleźć cały tekst, który na datę wygląda.
    var DATE_HINT = /\b(ago|temu|today|yesterday|dzisiaj|wczoraj)\b|\d{4}-\d{2}-\d{2}|(19|20)\d{2}/i;
    var DATE_TEXT = /^(?:(?:added|uploaded|published|posted|submitted|released|dodano|opublikowano|date)\s*(?:on\b)?\s*:?\s*)?(?:(?:about |over |almost |ok\. |ponad |prawie )?(?:\d{1,3}|an?|one)?\s*\p{L}+\.?\s+(?:ago|temu)|today|yesterday|dzisiaj|wczoraj|\d{4}-\d\d-\d\d.{0,15}|\d{1,2}[.\/-]\d{1,2}[.\/-]\d{4}|\d{1,2}(?:st|nd|rd|th|\.)?\s+\p{L}{3,}\.?,?\s+\d{4}|\p{L}{3,}\.?\s+\d{1,2}(?:st|nd|rd|th)?,?\s+\d{4})$/iu;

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

    /**
     * Klasy kart ([tokens]: klasy każdej karty) bez tych, które opisują film, a nie budowę karty: `post-123`, `tag-…`, `category-…`.
     * Dwa filmy z różnymi kategoriami to nadal jedna lista. Taką klasę zdradza nazwa działu na początku albo to, że co najmniej
     * trzy karty na dziesięć mają w tym samym miejscu inną końcówkę.
     */
    function buildClasses(tokens) {
        var ends = new Map();
        tokens.forEach(function (list) {
            list.forEach(function (t) {
                var i = t.indexOf('-');
                if (i < 1) return;
                var head = t.slice(0, i);
                if (!ends.has(head)) ends.set(head, new Set());
                ends.get(head).add(t);
            });
        });
        var many = Math.max(3, tokens.length * 0.3);
        return tokens.map(function (list) {
            return list.filter(function (t) {
                var i = t.indexOf('-');
                return i < 1 || !(isSection(t.slice(0, i)) || ends.get(t.slice(0, i)).size >= many);
            });
        });
    }

    /**
     * Sygnatury kart jednej listy ([entries] z tym samym rodzicem), z klas budowy karty. Gdy mimo to większość kart miałaby
     * osobną sygnaturę, liczą się tylko klasy wspólne dla co najmniej połowy kart. Bez tego każda karta byłaby osobną
     * grupą, czyli „boczną listą”.
     */
    function signaturesOf(entries) {
        if (entries.length < 3) return entries.map(function (e) { return signatureOf(e.card); });
        var tokens = buildClasses(entries.map(function (e) {
            return Array.from(new Set((e.card.getAttribute('class') || '').trim().split(/\s+/).filter(Boolean)));
        }));
        function sign(keep) {
            return entries.map(function (e, i) { return e.card.tagName + '|' + tokens[i].filter(keep).sort().join('.'); });
        }
        var sigs = sign(function () { return true; });
        if (new Set(sigs).size * 2 <= entries.length) return sigs;
        var counts = new Map();
        tokens.forEach(function (list) { list.forEach(function (t) { counts.set(t, (counts.get(t) || 0) + 1); }); });
        return sign(function (t) { return counts.get(t) * 2 >= entries.length; });
    }

    /** Czy grupa kart prowadzi głównie na obcą domenę, czyli jest zwykle blokiem reklam. */
    function foreign(group) {
        function base(host) { return host.split('.').slice(-2).join('.'); }
        var own = base(location.hostname);
        return group.items.filter(function (e) { try { return base(new URL(e.href).hostname) !== own; } catch (x) { return false; } }).length * 2 > group.items.length;
    }

    /** Czy własna grupa [g] wygląda na listę filmów przy obcej grupie wielkości [size]: długości przy filmach albo dość kart. */
    function rivals(g, size) {
        return g.items.length * 5 >= size || g.items.filter(function (e) { return durationOf(e.card) > 0; }).length * 2 >= g.items.length;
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

    /**
     * Ruchomy podgląd filmu, który strona trzyma w atrybutach kafelka: adres krótkiego filmu albo animacji, a dla kilku
     * klatek ich adresy w osobnych liniach. Pusty, gdy kafelek go nie ma. [image] to zwykła miniatura.
     */
    function previewOf(box, image) {
        var best = '';
        var rank = 0;
        function offer(u, r) { if (u && r > rank && u.length < 2000) { best = u; rank = r; } }
        function frames(urls) {
            var list = [];
            urls.forEach(function (u) { u = abs(u); if (u && list.indexOf(u) < 0) list.push(u); });
            if (list.length < 3) return;
            var step = Math.max(1, list.length / MAX_FRAMES);
            var some = [];
            for (var i = 0; i < list.length && some.length < MAX_FRAMES; i += step) some.push(list[Math.floor(i)]);
            offer(some.join('\n'), 3);
        }
        /** Klatki o adresach różniących się tylko numerem: [base]1.jpg, [base]2.jpg… */
        function numbered(base, count, end) {
            var n = parseInt(count, 10);
            if (!(n >= 3 && n <= 60)) return;
            var urls = [];
            for (var i = 1; i <= n; i++) urls.push(base + i + end);
            frames(urls);
        }
        var nodes = [box].concat(Array.prototype.slice.call(box.querySelectorAll('*'), 0, 80));
        nodes.forEach(function (el) {
            for (var i = 0; i < el.attributes.length; i++) {
                var name = el.attributes[i].name;
                var value = el.attributes[i].value;
                if (!value || value.length > 20000 || /^(href|class|style|alt|title|id|srcset|data-srcset|sizes)$/i.test(name)) continue;
                var named = PREVIEW_NAME.test(name);
                if (/^data-(cnt|screenshots|(thumb|frame)s?-?count)$/i.test(name)) {
                    var one = /^(.*\/)\d{1,2}(\.(?:jpe?g|webp|png)(?:\?.*)?)$/i.exec(image || '');
                    if (one) numbered(one[1], value, one[2]);
                    continue;
                }
                var rotation = /rotationStart\(\s*this\s*,\s*['"]([^'"]+)['"]\s*,\s*(\d+)/i.exec(value);
                if (rotation) { numbered(rotation[1], rotation[2], '.jpg'); continue; }
                if (/^on/i.test(name)) continue;
                value = value.replace(/\\\//g, '/');
                if (/^\S+$/.test(value) && VIDEO_FILE.test(value) && !/["'{}<>]/.test(value)) { offer(abs(value), named ? 5 : 4); continue; }
                var inside = /(?:https?:)?\/\/[^\s"'<>|,{}]+?\.(?:mp4|webm|m4v)(?:\?[^\s"'<>|,{}]*)?(?=$|[\s"'<>|,}])/i.exec(value);
                if (inside) { offer(abs(inside[0]), named ? 5 : 4); continue; }
                var images = value.match(/(?:https?:)?\/[^\s"'<>|,;]+\.(?:jpe?g|webp|png)(?:\?[^\s"'<>|,;]*)?/gi);
                if (images && images.length >= 3) { frames(images); continue; }
                if (!named || !/^(https?:)?\/[^\s"'<>{}]+$/i.test(value) || /\.(jpe?g|png|svg|avif|js|css)(\?|#|$)/i.test(value)) continue;
                // Adres bez rozszerzenia może być filmem; okaże się to dopiero po pobraniu.
                offer(abs(value), /\.(gif|webp)(\?|#|$)/i.test(value) ? 2 : 1);
            }
        });
        return best;
    }

    function parseClock(text) {
        var m = CLOCK.exec(text || '');
        if (!m) return 0;
        var parts = m[1].split(':').map(function (n) { return parseInt(n, 10); });
        var sec = 0;
        parts.forEach(function (n) { sec = sec * 60 + n; });
        return sec > 0 && sec < 86400 ? sec : 0;
    }

    /** Czas w zapisie ISO 8601 („PT12M30S”); 0, gdy to coś innego. */
    function isoSeconds(text) {
        var iso = clean(text).match(/^P?(?:0D)?T?(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)(?:\.\d+)?S)?$/i);
        var sec = iso ? (+iso[1] || 0) * 3600 + (+iso[2] || 0) * 60 + (+iso[3] || 0) : 0;
        return sec < 86400 ? sec : 0;
    }

    function durationOf(card) {
        var meta = card.querySelector('[itemprop="duration"]');
        if (meta) {
            var iso = isoSeconds(meta.getAttribute('content') || meta.getAttribute('datetime') || meta.textContent);
            if (iso) return iso;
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

    /** Data dodania podana na kafelku, tak jak ją zapisano; pusta, gdy jej nie ma. Liczy się tylko cały tekst elementu, a nie kawałek tytułu. */
    function dateOf(box, title) {
        var meta = box.querySelector('[itemprop="uploadDate"], [itemprop="datePublished"]');
        if (meta) {
            var given = clean(meta.getAttribute('content') || meta.getAttribute('datetime') || meta.textContent);
            if (DATE_HINT.test(given)) return given.slice(0, 40);
        }
        var time = box.querySelector('time[datetime]');
        if (time && /^\d{4}-\d{2}-\d{2}/.test(time.getAttribute('datetime').trim())) return time.getAttribute('datetime').trim().slice(0, 40);
        if (!DATE_HINT.test(box.textContent)) return '';
        var all = box.querySelectorAll('*');
        for (var i = 0; i < all.length && i < 80; i++) {
            var text = clean(all[i].textContent);
            if (text.length < 5 || text.length > 60 || text === title || /^(H\d|SCRIPT|STYLE)$/.test(all[i].tagName)) continue;
            var parts = text.split(/\s*[·•|]\s*/);
            for (var j = 0; j < parts.length; j++) if (DATE_TEXT.test(parts[j])) return parts[j].slice(0, 40);
        }
        return '';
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

    function titleOf(card, anchor, thumb, sure) {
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
        // Tytuł bywa drugim linkiem do tego samego filmu obok miniatury; w kafelku wskazanym przez użytkownika także zwykłym tekstem.
        if (anchor) card.querySelectorAll('a[href]').forEach(function (x) { if (x !== anchor && x.href === anchor.href) cand.push(clean(x.textContent)); });
        if (sure) cand.push(clean(card.textContent));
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

    /** Tekst do porównań: małe litery, bez polskich znaków i interpunkcji (jak VideoSearchMatcher.normalize). */
    function plain(text) {
        return String(text || '').toLowerCase().replace(/ł/g, 'l').replace(/ø/g, 'o').replace(/đ/g, 'd').replace(/ß/g, 's')
            .normalize('NFD').replace(/\p{Mn}+/gu, '').replace(/[^\p{L}\p{N}]+/gu, ' ').trim();
    }

    function pathOf(href) {
        try {
            return new URL(href).pathname.split('/').filter(Boolean).map(function (p) {
                try { return decodeURIComponent(p); } catch (e) { return p; }
            });
        } catch (e) { return []; }
    }

    function addName(list, value) {
        // Licznik filmów przy nazwie („Jan Nowak (12)”) nie należy do nazwy.
        var name = clean(value).replace(/\s*\(?\d+\)?$/, function (m) { return /[()]/.test(m) ? '' : m; }).slice(0, 60);
        if (name.length < 2 || list.length >= 12) return;
        var key = plain(name);
        if (key && !list.some(function (n) { return plain(n) === key; })) list.push(name);
    }

    /**
     * Osoby ([a]), tagi ([k]) i kategorie ([y]) kafelka: linki do działów i klasy wpisów WordPressa (`actors-jan-nowak`, `tag-koncert`).
     * [box] to największy fragment strony należący tylko do tego filmu.
     */
    function labelsOf(box) {
        var out = { a: [], k: [], y: [] };
        var as = box.querySelectorAll('a[href]');
        for (var i = 0; i < as.length && i < 40; i++) {
            var parts = pathOf(abs(as[i].getAttribute('href')));
            for (var j = 0; j + 1 < parts.length; j++) {
                var list = PERSON_SECTION.test(parts[j]) ? out.a : TAG_SECTION.test(parts[j]) ? out.k : CATEGORY_SECTION.test(parts[j]) ? out.y : null;
                // Link do wytwórni albo kanału nie jest nazwą, której szukamy.
                if (!list && (STUDIO_SECTION.test(parts[j]) || CHANNEL_SECTION.test(parts[j]))) break;
                if (!list) continue;
                var text = clean(as[i].textContent);
                addName(list, text.length >= 2 && text.length <= 60 ? text : parts[parts.length - 1].replace(/[-_+]+/g, ' '));
                break;
            }
        }
        for (var el = box, d = 0; el && d < 3; el = el.parentElement, d++) {
            var cls = (el.getAttribute('class') || '').split(/\s+/);
            if (!cls.some(function (c) { return /^post-\d+$/.test(c); })) continue;
            cls.forEach(function (c) {
                var cut = c.indexOf('-');
                if (cut < 1) return;
                var kind = c.slice(0, cut);
                var name = c.slice(cut + 1).replace(/-/g, ' ');
                // Klasy wyglądu („star-rating”, „model-card”) to nie nazwy.
                if (/^(rating|ratings|card|item|items|list|link|name|names|box|wrap|wrapper|thumb|grid|info|count|label|title|block|\d+)( |$)/i.test(name)) return;
                if (PERSON_SECTION.test(kind)) addName(out.a, name);
                else if (TAG_SECTION.test(kind)) addName(out.k, name);
                else if (CATEGORY_SECTION.test(kind)) { if (name !== 'uncategorized') addName(out.y, name); }
            });
            break;
        }
        return out;
    }

    /** Największy przodek każdej karty, w którym nie ma innego filmu: tam strony trzymają osoby i tagi. */
    function boxesOf(entries) {
        var counts = new Map();
        entries.forEach(function (e) {
            for (var el = e.card, d = 0; el && d < 12; el = el.parentElement, d++) counts.set(el, (counts.get(el) || 0) + 1);
        });
        return function (card) {
            var box = card;
            for (var d = 0; entries.length > 2 && d < 4; d++) {
                var p = box.parentElement;
                if (!p || counts.get(p) !== 1 || /^(BODY|HTML|MAIN|UL|OL|SECTION)$/.test(p.tagName)) break;
                box = p;
            }
            return box;
        };
    }

    /** Linki do działów szukanych nazw (window.__bgvsWant, znormalizowane): ostatnia część adresu to nazwa, w dziale także z numerem (`/models/nazwa-123`). */
    function wantedLinks() {
        var want = window.__bgvsWant;
        if (!want || !want.length) return [];
        var out = [];
        var seen = {};
        var as = document.querySelectorAll('a[href]');
        for (var i = 0; i < as.length && i < 5000 && out.length < 12; i++) {
            var u = sameOrigin(as[i].getAttribute('href'));
            if (!u || seen[u]) continue;
            var parts = pathOf(u);
            if (parts.length < 2) continue;
            var name = plain(parts[parts.length - 1].replace(/\.(html?|php)$/i, ''));
            var n = want.indexOf(name);
            // Tak samo jak SectionPatterns.number: numer bez nazwy działu wcześniej w adresie to zwykle film.
            if (n < 0 && parts.slice(0, -1).some(isSection)) n = Math.max(want.indexOf(name.replace(/ \d+$/, '')), want.indexOf(name.replace(/^\d+ /, '')));
            // Adres działu bywa inny niż jego nazwa; wtedy świadczy o nim cały tekst linku (x: 1), bez licznika filmów.
            var text = n < 0 && parts.slice(0, -1).some(isSection) ? clean(as[i].textContent) : '';
            var byText = text.length > 1 && text.length < 80 ? Math.max(want.indexOf(plain(text)), want.indexOf(plain(text.replace(/\s*\(?\d[\d.,]*\)?$/, '')))) : -1;
            if (n < 0 && byText < 0) continue;
            seen[u] = 1;
            out.push(n < 0 ? { u: u, n: byText, x: 1 } : { u: u, n: n });
        }
        return out;
    }

    /**
     * Filtry samej strony: linki z szukaną nazwą, które zostają na tej samej liście, tylko ją zawężają
     * (`/search/jan/?category=pop` na `/search/jan/` albo `/models/jan/pop/` na `/models/jan/`).
     */
    function filterLinks() {
        var want = window.__bgvsWant;
        if (!want || want.length < 2) return [];
        var out = [];
        var seen = {};
        var base = location.pathname.replace(/\/$/, '');
        if (!base && !location.search) return out;
        var as = document.querySelectorAll('a[href]');
        for (var i = 0; i < as.length && i < 5000 && out.length < 12; i++) {
            var text = clean(as[i].textContent);
            if (text.length < 2 || text.length > 80) continue;
            var n = Math.max(want.indexOf(plain(text)), want.indexOf(plain(text.replace(/\s*\(?\d[\d.,]*\)?$/, ''))));
            if (n < 0) continue;
            var u = sameOrigin(as[i].getAttribute('href'));
            if (!u || seen[u] || u === here()) continue;
            var to = new URL(u);
            var path = to.pathname.replace(/\/$/, '');
            var kept = true;
            // Zapytanie wpisane w adresie musi zostać, inaczej to zwykły dział, a nie filtr tej listy.
            new URLSearchParams(location.search).forEach(function (v, k) { if (v && !/^(page|p|paged)$/i.test(k) && to.searchParams.get(k) !== v) kept = false; });
            if (!kept || (path !== base && (!base || path.indexOf(base + '/') !== 0)) || (path === base && to.search.length <= location.search.length)) continue;
            seen[u] = 1;
            out.push({ u: u, n: n });
        }
        return out;
    }

    function isSection(word) {
        return PERSON_SECTION.test(word) || TAG_SECTION.test(word) || CATEGORY_SECTION.test(word) || STUDIO_SECTION.test(word) || CHANNEL_SECTION.test(word);
    }

    /** Spisy osób (p), tagów (t) i kategorii (g), np. `/models`: tam szukamy działu, którego linku nie ma na tej stronie. */
    function indexLinks() {
        var out = { p: [], t: [], g: [] };
        if (!window.__bgvsWant || !window.__bgvsWant.length) return out;
        var as = document.querySelectorAll('a[href]');
        for (var i = 0; i < as.length && i < 5000; i++) {
            var u = sameOrigin(as[i].getAttribute('href'));
            if (!u || u.indexOf('?') >= 0) continue;
            var parts = pathOf(u);
            if (!parts.length || parts.length > 3) continue;
            var last = parts[parts.length - 1];
            var list = PERSON_SECTION.test(last) ? out.p : TAG_SECTION.test(last) ? out.t : CATEGORY_SECTION.test(last) ? out.g : null;
            if (list && list.length < 3 && list.indexOf(u) < 0) list.push(u);
        }
        return out;
    }

    /** Kafelki wskazane przez użytkownika („Wskaż na stronie”). Pusta lista, gdy wskazania nie ma albo strona się zmieniła. */
    function pointed() {
        var hint = window.__bgvsHint;
        if (!hint || !hint.card) return [];
        var cards;
        try { cards = document.querySelectorAll(hint.card); } catch (e) { return []; }
        var out = [];
        for (var i = 0; i < cards.length && i < MAX_THUMBS; i++) {
            var node = cards[i].matches(THUMB) ? cards[i] : cards[i].querySelector(THUMB);
            var a = cards[i].matches('a[href]') ? cards[i] : linkOf(cards[i], node || cards[i]);
            var href = a ? sameOrigin(a.getAttribute('href')) : '';
            if (href && href !== here()) out.push({ card: cards[i], node: node, a: a, href: href, img: node ? imageOf(node) : '' });
        }
        return out;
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

    /** Adres bez różnic, które nie zmieniają filmu: protokół, „www.”, fragment i końcowy ukośnik. */
    function urlKey(u) { return u.replace(/^https?:\/\/(www\.)?/i, '').replace(/#.*$/, '').replace(/\/$/, ''); }

    /**
     * Filmy opisane w danych strukturalnych strony (JSON-LD i microdata schema.org), według adresu. Uzupełniają kafelki
     * o tytuł, miniaturę i długość, a gdy kafelków nie udało się rozpoznać, zastępują listę.
     */
    function structured() {
        var VIDEO = /^(https?:\/\/schema\.org\/)?(VideoObject|Movie|Episode|TVEpisode|Clip)$/i;
        var found = new Map();
        var budget = 5000;

        function put(url, title, image, sec, order, people, tags, date) {
            var u = abs(url);
            if (!u || !/^https?:/.test(u) || urlKey(u) === urlKey(location.href)) return;
            var key = urlKey(u);
            var old = found.get(key);
            var item = { u: u, t: clean(title).slice(0, 200), i: image && !BAD_IMG.test(image) ? image : '', d: sec, order: order, a: people || [], k: tags || [], p: clean(date).slice(0, 40) };
            if (!old) found.set(key, item);
            else { old.t = old.t || item.t; old.i = old.i || item.i; old.d = old.d || item.d; if (!old.a.length) old.a = item.a; if (!old.k.length) old.k = item.k; old.p = old.p || item.p; }
        }

        function first(value) {
            if (Array.isArray(value)) value = value[0];
            if (value && typeof value === 'object') value = value.url || value.contentUrl || value['@id'];
            return typeof value === 'string' ? value : '';
        }

        /** Nazwy z `actor` albo `keywords`: napis z przecinkami, lista napisów lub obiektów z `name`. */
        function names(value, split) {
            var list = [];
            [].concat(value || []).slice(0, 20).forEach(function (v) {
                var text = v && typeof v === 'object' ? v.name : v;
                if (typeof text !== 'string') return;
                (split ? text.split(',') : [text]).forEach(function (t) { addName(list, t); });
            });
            return list;
        }

        function string(value) { return typeof value === 'string' ? value : ''; }

        function walk(node, inList) {
            if (!node || typeof node !== 'object' || budget-- <= 0) return;
            if (Array.isArray(node)) { node.forEach(function (n) { walk(n, inList); }); return; }
            var types = [].concat(node['@type'] || []).map(String);
            if (types.indexOf('BreadcrumbList') >= 0) return;
            var image = abs(first(node.thumbnailUrl) || first(node.thumbnail) || first(node.image));
            // Pozycja listy bez typu filmu liczy się tylko z miniaturą, żeby lista działów nie udawała filmów.
            if (types.some(function (t) { return VIDEO.test(t); }) || (inList && image && node.name)) {
                put(first(node.url) || first(node.mainEntityOfPage) || string(node['@id']), string(node.name) || string(node.headline), image, isoSeconds(string(node.duration)), found.size, names(node.actor || node.actors), names(node.keywords, true), string(node.uploadDate) || string(node.datePublished));
            }
            for (var key in node) {
                if (node[key] && typeof node[key] === 'object') walk(node[key], key === 'itemListElement' || (inList && key === 'item'));
            }
        }

        var scripts = document.querySelectorAll('script[type*="ld+json" i]');
        for (var i = 0; i < scripts.length && i < 50; i++) {
            var raw = scripts[i].textContent || '';
            if (raw.length > 2000000) continue;
            // Częsty błąd stron: prawdziwe znaki nowej linii i tabulatory w środku napisów.
            try { walk(JSON.parse(raw.replace(/[\u0000-\u001f]+/g, ' ')), false); } catch (e) {}
        }

        var scopes = document.querySelectorAll('[itemscope][itemtype*="VideoObject" i], [itemscope][itemtype$="schema.org/Movie" i]');
        for (var s = 0; s < scopes.length && s < MAX_ITEMS; s++) {
            var prop = function (name) {
                var el = scopes[s].querySelector('[itemprop~="' + name + '"]');
                if (!el) return '';
                return el.getAttribute('content') || el.getAttribute('href') || el.getAttribute('src') || el.getAttribute('datetime') || clean(el.textContent);
            };
            var link = scopes[s].querySelector('a[href]');
            put(prop('url') || (link ? link.getAttribute('href') : ''), prop('name'), abs(prop('thumbnailUrl') || prop('thumbnail')), isoSeconds(prop('duration')), found.size, names(prop('actor')), names(prop('keywords'), true), prop('uploadDate') || prop('datePublished'));
        }
        return found;
    }

    /** Tytuł ucięty na kafelku („Spacer nad jez…”) zastępuje pełny z danych strony, jeśli zaczyna się tak samo. */
    function fullTitle(title, known) {
        if (!known) return title;
        var cut = title.replace(/\s*(…|\.\.\.)$/, '');
        return !title || (cut !== title && known.length > cut.length && known.toLowerCase().indexOf(cut.toLowerCase()) === 0) ? known : title;
    }

    function extract() {
        var marked = pointed();
        var entries = marked.length ? marked : collect();
        var known = structured();
        // Grupy po (rodzic + sygnatura karty): największa grupa to właściwa lista wyników, pozostałe to polecane i boczne.
        var parents = new Map();
        entries.forEach(function (e) {
            var key = e.card.parentElement;
            if (!parents.has(key)) parents.set(key, []);
            parents.get(key).push(e);
        });
        var list = [];
        parents.forEach(function (members, parent) {
            var sigs = signaturesOf(members);
            var map = {};
            members.forEach(function (e, i) { (map[sigs[i]] = map[sigs[i]] || []).push(e); });
            for (var sig in map) list.push({ parent: parent, sig: sig, items: map[sig] });
        });
        list.sort(function (x, y) { return y.items.length - x.items.length; });
        // Reklam bywa więcej niż filmów (np. w dziale aktorki), więc obca grupa ustępuje własnej liście filmów.
        if (list.length > 1 && foreign(list[0])) {
            var size = list[0].items.length;
            var mine = list.findIndex(function (g) { return !foreign(g) && rivals(g, size); });
            if (mine > 0) list.unshift(list.splice(mine, 1)[0]);
        }
        var rank = new Map();
        list.forEach(function (g, i) { g.items.forEach(function (e) { rank.set(e, marked.length ? 0 : i); }); });
        var out = [];
        var urls = new Set();
        var boxOf = boxesOf(entries);
        function labelled(item, l) {
            ['a', 'k', 'y'].forEach(function (key) { if (l[key] && l[key].length) item[key] = l[key]; });
            return item;
        }
        entries.forEach(function (e) {
            if (urls.has(e.href) || out.length >= MAX_ITEMS) return;
            var data = known.get(urlKey(e.href)) || { t: '', i: '', d: 0, a: [], k: [] };
            var title = fullTitle(titleOf(e.card, e.a, e.node, marked.length > 0), data.t);
            if (!title) return;
            urls.add(e.href);
            var box = boxOf(e.card);
            var labels = labelsOf(box);
            data.a.forEach(function (n) { addName(labels.a, n); });
            data.k.forEach(function (n) { addName(labels.k, n); });
            var item = { u: e.href, t: title, i: e.img || data.i, d: durationOf(e.card) || data.d, g: Math.min(rank.get(e) || 0, 9) };
            var date = data.p || dateOf(box, title);
            if (date) item.p = date;
            var moving = previewOf(box, item.i);
            if (moving) item.v = moving;
            out.push(labelled(item, labels));
        });
        if (out.length === 0) {
            // Kafelków nie ma albo mają nieznaną budowę, a strona sama podaje listę filmów. Jeden lub dwa to za mało na listę.
            var listed = Array.from(known.values()).filter(function (v) { return v.t; }).sort(function (a, b) { return a.order - b.order; });
            if (listed.length >= 3) return listed.slice(0, MAX_ITEMS).map(function (v) { return labelled(v.p ? { u: v.u, t: v.t, i: v.i, d: v.d, g: 0, p: v.p } : { u: v.u, t: v.t, i: v.i, d: v.d, g: 0 }, v); });
        }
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
        var hint = window.__bgvsHint;
        try { if (hint && hint.next) a = document.querySelector(hint.next); } catch (e) {}
        if (a && (disabled(a) || !hrefOf(a) || hrefOf(a) === here())) a = null;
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

    // WordPress: adres kolejnej strony jest tam stały, a 404 oznacza koniec wyników.
    function isWordPress() {
        var gen = document.querySelector('meta[name="generator"]');
        if (gen && /wordpress/i.test(gen.getAttribute('content') || '')) return true;
        return !!document.querySelector('link[href*="/wp-content/" i], script[src*="/wp-content/" i], link[href*="/wp-includes/" i], script[src*="/wp-includes/" i]');
    }

    // Kod HTTP dokumentu (Navigation Timing); 0, gdy przeglądarka go nie podaje. Strony pobrane w tle dostają kod osobno.
    function httpCode() {
        try { return performance.getEntriesByType('navigation')[0].responseStatus || 0; } catch (e) { return 0; }
    }

    /** Czy strona pisze nad listą, że nic nie znalazła; filmy pod takim napisem są tylko polecane. */
    function nothingFound() {
        var nodes = document.querySelectorAll('h1, h2, h3, h4, p, [class*="notfound" i], [class*="not-found" i], [class*="no-result" i], [class*="noresult" i], [class*="nothing" i]');
        for (var i = 0; i < nodes.length && i < 400; i++) {
            var el = nodes[i];
            if (el.closest('header nav, footer, script, template, noscript, [hidden]') || !(document.defaultView ? visible(el) : !/display\s*:\s*none/i.test(el.getAttribute('style') || ''))) continue;
            var text = '';
            // Tekst samego napisu, bez filmów, które bywają w tym samym bloku.
            for (var n = el.firstChild; n; n = n.nextSibling) if (n.nodeType === 3 || !(n.querySelector && n.querySelector('img, a[href]'))) text += ' ' + (n.textContent || '');
            text = clean(text);
            if (text.length < 200 && NONE_TEXT.test(text)) return true;
        }
        return false;
    }

    var pg = pager();
    var items = extract();
    var heading = document.querySelector('h1');
    var scroller = document.scrollingElement || document.documentElement;
    return {
        rs: document.readyState, code: httpCode(), url: location.href, title: document.title || '', items: items, next: findNext(pg),
        pl: pg.links, cur: pg.cur, more: findMore(), doc: window.__bgvsDoc, quiet: Date.now() - (window.__bgvsMut || 0),
        hd: heading ? clean(heading.textContent).slice(0, 150) : '', sl: wantedLinks(), fl: filterLinks(), ix: indexLinks(),
        wp: isWordPress(), lz: lazyCount(), none: nothingFound(), h: scroller ? scroller.scrollHeight : 0, y: scroller ? scroller.scrollTop : 0
    };
};
