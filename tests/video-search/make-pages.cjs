// Buduje strony testowe wyszukiwarki wideo (pages/*.json). Uruchom po zmianie tego pliku: node make-pages.cjs
// Strony są zmyślone i odtwarzają budowę typowych serwisów. Próbki z aplikacji („Zapisz stronę testową”) mają ten sam format.
const fs = require('fs');
const path = require('path');

const WORDS = ['spacer', 'nad', 'jeziorem', 'stara', 'latarnia', 'nocny', 'pociąg', 'zimowy', 'las', 'gotowanie', 'zupy', 'rower', 'górski', 'targ', 'rybny'];
const title = (i) => [0, 3, 7, 11].map((k) => WORDS[(i * 5 + k * (i % 4 + 1)) % WORDS.length]).join(' ') + ' ' + i;
const range = (n, f) => Array.from({ length: n }, (_, i) => f(i + 1)).join('\n');
const time = (i) => `${5 + (i % 40)}:${String((i * 7) % 60).padStart(2, '0')}`;
const page = (body, head = '') => `<!DOCTYPE html>\n<html lang="pl"><head><title>Szukaj</title>${head}</head><body>${body}</body></html>`;
const tile = (i, extra = '') => `<div class="thumb-item"><a href="/video/${1000 + i}/film-${i}/" title="${title(i)}"><img src="data:image/gif;base64,R0lGODlhAQABAAAAACw=" data-src="https://cdn.example.com/t/${i}/podglad.mp4?x=1" data-original="https://cdn.example.com/t/${i}/1.jpg" alt=""></a><span class="duration">${time(i)}</span>${extra}</div>`;
const pager = (cur, last, href) => `<div class="pagination">${range(last, (n) => n === cur ? `<span class="current">${n}</span>` : `<a href="${href(n)}">${n}</a>`)}${cur < last ? `<a class="next" href="${href(cur + 1)}">Next</a>` : ''}</div>`;

const pages = {
  'grid-pager': {
    url: 'https://example.com/search?q=kot',
    html: page(`<header><img src="/logo.png"></header><main><div class="list">${range(24, tile)}</div>${pager(1, 5, (n) => `/search?q=kot&page=${n}`)}</main>`),
    expected: { items: 24, thumbs: 24, durations: 24, side: 0, next: 'https://example.com/search?q=kot&page=2', pager: 4, cur: 1, more: '', wp: false },
  },
  'last-page': {
    url: 'https://example.com/search?q=kot&page=5',
    html: page(`<main><div class="list">${range(9, tile)}</div>${pager(5, 5, (n) => `/search?q=kot&page=${n}`)}</main>`),
    expected: { items: 9, durations: 9, side: 0, next: '', cur: 5 },
  },
  // Data dodania na kafelku: zwykły tekst (KVS), <time>, dane strony; tytuł podobny do daty nią nie jest.
  'dates-ago': {
    url: 'https://example.com/search?q=kot',
    html: page(`<main><div class="list">${range(12, (i) => tile(i, `<strong class="title">${i === 3 ? '3 days ago' : title(i)}</strong><div class="added"><em>${i + 1} months ago</em></div>`))}</div></main>`),
    expected: { items: 12, durations: 12, side: 0, dates: 12 }, first: { p: '2 months ago' },
  },
  'dates-time': {
    url: 'https://example.com/search?q=kot',
    html: page(`<main><div class="list">${range(12, (i) => tile(i, i % 2 ? `<time datetime="2026-05-${10 + i}T10:00:00">dawno</time>` : `<p class="info">${i}25 views · May ${i}, 2026</p>`))}</div></main>`),
    expected: { items: 12, durations: 12, side: 0, dates: 12 }, first: { p: '2026-05-11T10:00:00' },
  },
  'dates-none': {
    url: 'https://example.com/search?q=kot',
    html: page(`<main><div class="list">${range(12, (i) => tile(i, `<strong class="title">Koncert May ${i}, 2026 cały</strong><span>2026 views</span><p>dawno temu nad rzeką</p>`))}</div></main>`),
    expected: { items: 12, durations: 12, side: 0, dates: 0 },
  },
  'dates-data': {
    url: 'https://example.com/search?q=kot',
    html: page(`<main><div class="list">${range(12, (i) => tile(i))}</div></main><script type="application/ld+json">[${Array.from({ length: 12 }, (_, i) => `{"@type":"VideoObject","name":"${title(i + 1)}","url":"/video/${1001 + i}/film-${i + 1}/","uploadDate":"2026-05-04T10:00:00Z"}`).join(',')}]</script>`),
    expected: { items: 12, durations: 12, side: 0, dates: 12 }, first: { p: '2026-05-04T10:00:00Z' },
  },
  // Każda karta ma własne klasy: to nadal jedna lista, a nie osobne „boczne” grupy.
  wordpress: {
    url: 'https://example.com/?s=kot',
    html: page(`<main id="main">${range(12, (i) => `<article class="post-${500 + i} post type-post thumb-block tag-temat-${i} category-dzial-${i % 3}"><a href="https://example.com/film-${i}/"><img data-src="https://example.com/wp-content/uploads/${i}.jpg"><span class="duration">${time(i)}</span></a><h2 class="entry-title"><a href="https://example.com/film-${i}/">${title(i)}</a></h2></article>`)}</main><nav class="pagination"><a href="https://example.com/page/2/?s=kot">Next</a></nav>`, '<meta name="generator" content="WordPress 6"><link rel="stylesheet" href="/wp-content/themes/x/style.css">'),
    expected: { items: 12, thumbs: 12, durations: 12, side: 0, next: 'https://example.com/page/2/?s=kot', wp: true },
  },
  // KVS: numery stron tylko w data-parameters, lista doładowywana blokiem.
  kvs: {
    url: 'https://example.com/search/kot/',
    html: page(`<div class="main-content"><div class="list-videos">${range(20, (i) => `<div class="item"><a href="https://example.com/videos/${i}/film-${i}/" title="${title(i)}"><div class="img"><img class="thumb lazy-load" data-original="https://example.com/contents/${i}.jpg"></div><strong class="title">${title(i)}</strong><div class="duration">${time(i)}</div></a></div>`)}</div><div class="pagination"><ul><li class="page-current"><span>1</span></li><li class="page"><a href="#search" data-action="ajax" data-block-id="list_videos" data-parameters="q:kot;from_videos:02">2</a></li><li class="next"><a href="#search" data-action="ajax" data-block-id="list_videos" data-parameters="q:kot;from_videos:02">Next</a></li></ul></div></div>`),
    expected: { items: 20, thumbs: 20, durations: 20, side: 0, next: 'https://example.com/search/kot/?mode=async&function=get_block&block_id=list_videos&q=kot&from_videos=2', cur: 1 },
  },
  'load-more': {
    url: 'https://example.com/szukaj/kot',
    html: page(`<main><ul class="grid">${range(18, (i) => `<li class="card"><a href="/film/${i}"><img srcset="/a/${i}-s.jpg 200w, /a/${i}-l.jpg 600w"></a><h3>${title(i)}</h3><time>${time(i)}</time></li>`)}</ul><button type="button">Pokaż więcej</button></main>`),
    expected: { items: 18, thumbs: 18, durations: 18, side: 0, next: '', more: 'Pokaż więcej' },
  },
  // Reklamy i polecane obok wyników nie mogą trafić do głównej listy.
  'side-list-and-ads': {
    url: 'https://example.com/search?q=kot',
    html: page(`<main><div class="list">${range(16, (i) => i % 8 === 0 ? `<div class="thumb-item ad-slot"><a href="https://ads.example.net/${i}"><img src="https://ads.example.net/${i}.jpg"></a>Reklama ${i}</div>` : tile(i))}</div><div class="related">${range(4, (i) => tile(200 + i))}</div></main>`),
    expected: { items: 18, side: 4, next: '' },
  },
  // Ruchome podglądy w atrybutach: film, film w zapisie JSON, lista klatek, klatki z numerem, obrót przy najechaniu. Zwykły obrazek to nie podgląd.
  'moving-thumbs': {
    url: 'https://example.com/search?q=kot',
    html: page(`<main><div class="list">${range(8, (i) => {
      const extra = ['', 'data-preview="/p/1.mp4?a=1&amp;amp;b=2"', `data-info='{"clip":"https:\\/\\/cdn.example.com\\/p\\/2.webm"}'`, 'data-thumbs="/f/a.jpg,/f/b.jpg,/f/c.jpg"', 'data-cnt="4"', `onmouseover="KT_rotationStart(this, '/r/', 3)"`, 'data-preview="/big/6.jpg"', 'data-preview="/p/7.gif"', 'data-trailer="/get/8"'][i];
      return `<div class="thumb-item"><a href="/video/${1000 + i}/"><img src="/t/${i}/1.jpg" ${extra}></a><p class="title">${title(i)}</p></div>`;
    })}</div></main>`),
    expected: { items: 8, thumbs: 8, next: '' },
    previews: ['https://example.com/p/1.mp4?a=1&b=2', 'https://cdn.example.com/p/2.webm', 'https://example.com/f/a.jpg\nhttps://example.com/f/b.jpg\nhttps://example.com/f/c.jpg',
      [1, 2, 3, 4].map((n) => `https://example.com/t/4/${n}.jpg`).join('\n'), [1, 2, 3].map((n) => `https://example.com/r/${n}.jpg`).join('\n'), '', 'https://example.com/p/7.gif', 'https://example.com/get/8'],
  },
  // Kafelki bez czasu i z uciętym tytułem; resztę podaje JSON-LD (z nową linią w napisie, jak na wielu stronach).
  'json-ld-fills-cards': {
    url: 'https://example.com/search?q=kot',
    html: page(`<main><div class="list">${range(10, (i) => `<div class="thumb-item"><a href="/video/${1000 + i}/film-${i}"><img src="https://cdn.example.com/${i}.jpg"></a><p class="title">${title(i).slice(0, 12)}…</p></div>`)}</div></main>`,
      `<script type="application/ld+json">{"@context":"https://schema.org","@graph":[{"@type":"BreadcrumbList","itemListElement":[{"@type":"ListItem","position":1,"name":"Start","item":"https://example.com/start"}]},{"@type":"ItemList","itemListElement":[${range(10, (i) => `{"@type":"ListItem","position":${i},"item":{"@type":"VideoObject","name":"${title(i)}","description":"a
b","url":"https://www.example.com/video/${1000 + i}/film-${i}/","thumbnailUrl":["https://cdn.example.com/${i}.jpg"],"duration":"PT0H${5 + i}M30S"}}`).split('\n{').join(',{')}]}]}</script>`),
    expected: { items: 10, thumbs: 10, durations: 10, side: 0, next: '' },
    first: { t: title(1), d: 390 },
  },
  // Kafelki bez obrazków: lista pochodzi w całości z danych strony. Okruszki i sam opis strony to nie filmy.
  'json-ld-only': {
    url: 'https://example.com/search?q=kot',
    html: page(`<main>${range(5, (i) => `<div><a href="/f/${i}">${title(i)}</a></div>`)}</main>`,
      `<script type="application/ld+json">[${Array.from({ length: 5 }, (_, i) => `{"@type":["VideoObject"],"name":"${title(i + 1)}","url":"/f/${i + 1}","thumbnailUrl":"/t/${i + 1}.jpg","duration":"PT${i + 2}M"}`).join(',')},{"@type":"WebPage","url":"https://example.com/search?q=kot","name":"Szukaj"}]</script><script type="application/ld+json">{ zepsute </script>`),
    expected: { items: 5, thumbs: 5, durations: 5, side: 0, next: '' },
    first: { t: title(1), d: 120 },
  },
  microdata: {
    url: 'https://example.com/search?q=kot',
    html: page(`<main><div class="list">${range(8, (i) => `<div class="item" itemscope itemtype="http://schema.org/VideoObject"><meta itemprop="duration" content="T0H12M${10 + i}S"><a itemprop="url" href="/film/${i}"><img itemprop="thumbnailUrl" src="/t/${i}.jpg"></a><span itemprop="name">${title(i)}</span></div>`)}</div></main>`),
    expected: { items: 8, thumbs: 8, durations: 8, side: 0, next: '' },
    first: { t: title(1), d: 731 },
  },
  'no-results': {
    url: 'https://example.com/search?q=kot',
    html: page('<main><h1>kot</h1><p>Brak wyników dla tego zapytania.</p></main><footer>Serwis 18+</footer>'),
    expected: { items: 0, gate: '', none: true },
  },
  'age-page': {
    url: 'https://example.com/search?q=kot',
    html: page('<div class="box"><h1>Age verification</h1><p>You must be 18 or older to enter this website.</p><a href="/enter">Enter</a> <a href="https://other.example.net/">Leave</a></div>'),
    expected: { items: 0, gate: 'age', none: false },
  },
  'age-dialog': {
    url: 'https://example.com/search?q=kot',
    html: page('<main><h1>Filmy</h1></main><div role="dialog" aria-modal="true"><p>Czy masz ukończone 18 lat?</p><button>Tak, wchodzę</button><button>Nie</button></div>'),
    expected: { items: 0, gate: 'age', none: false },
  },
  'consent-dialog': {
    url: 'https://example.com/search?q=kot',
    html: page('<main></main><div role="dialog" aria-modal="true" class="cmp"><p>Dbamy o prywatność. Używamy plików cookie i prosimy o zgodę.</p><button>Ustawienia</button></div>'),
    expected: { items: 0, gate: 'consent', none: false },
  },
  // „18+” w stopce to nie pytanie o wiek.
  'footer-18': {
    url: 'https://example.com/search?q=kot',
    html: page('<main><h1>Filmy</h1><p>Ładowanie</p></main><footer>18+ only. All models are 18 years of age. <a href="/terms">Terms</a></footer>'),
    expected: { items: 0, gate: '', none: false },
  },
};

const dir = path.join(__dirname, 'pages');
fs.mkdirSync(dir, { recursive: true });
for (const [name, p] of Object.entries(pages)) fs.writeFileSync(path.join(dir, name + '.json'), JSON.stringify({ schema: 1, ...p }, null, 1) + '\n');
console.log(`Zapisano: ${Object.keys(pages).length}`);
