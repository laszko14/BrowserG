// Sprawdza skrypty „Sprawdź stronę” i „Wskaż na stronie”: opis strony głównej, spisy, wysłanie formularza,
// wskazywanie dotknięciem i odczyt według wskazań. node verify-site.cjs
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');

const js = (f) => fs.readFileSync(path.join(__dirname, '../../app/src/main/assets/JavaScript', f), 'utf8');
const site = js('video_search_site.js');
const picker = js('video_search_pick.js');
const actions = js('video_search_actions.js');
const extract = require('./extract.cjs');
const failures = [];
const check = (name, got, want) => { if (JSON.stringify(got) !== JSON.stringify(want)) failures.push(`${name}: jest ${JSON.stringify(got)}, ma być ${JSON.stringify(want)}`); };

const O = 'https://filmy.example';
const names = ['Jan Nowak', 'Anna Kowalska', 'Ewa Lis'];
const slug = (n) => n.toLowerCase().replace(/ /g, '-');
// Kafelki bez typowych śladów filmu: zwykły odczyt ich nie rozpoznaje, dopiero wskazanie.
const odd = Array.from({ length: 6 }, (_, i) => `<div class="kloc"><a href="/w?z=${i}${i}a"><img src="/m/${i}.jpg" width="160" height="90"></a><a href="/w?z=${i}${i}a">Opowieść numer ${i}</a></div>`).join('');
const pages = {
  '/': `<head><meta name="generator" content="WordPress 6"><link rel="https://api.w.org/" href="${O}/wp-json/"><link rel="search" type="application/opensearchdescription+xml" href="/osd.xml">
    <script type="application/ld+json">{"@type":"WebSite","potentialAction":{"@type":"SearchAction","target":{"@type":"EntryPoint","urlTemplate":"${O}/?s={search_term_string}"}}}</script></head>
    <body><nav><a href="/models/">Modelki</a><a href="/categories/">Kategorie</a><a href="/tags/">Tagi</a><a href="/wytw%C3%B3rnie/">Wytwórnie</a><a href="/channels/">Kanały</a><a href="https://obca.example/models/">Obce</a></nav>
    <form action="/login"><input type="text" name="q"><input type="password"></form><form action="/szukaj/" role="search"><input type="search" name="w"></form></body>`,
  '/models/': `<body><nav><a href="/kontakt/">Kontakt</a></nav>${names.map((n) => `<a href="/models/${slug(n)}/"><img alt="${n}" src="x.jpg"></a>`).join('')}</body>`,
  '/js/': `<body><input placeholder="Szukaj"><script>document.querySelector('input').addEventListener('keydown',function(e){if(e.key==='Enter'){e.preventDefault();location.href='/find/'+encodeURIComponent(this.value);}});</script></body>`,
  '/lista': `<body><div id="lista">${odd}</div><p><span class="dalej" onclick="window.klik=(window.klik||0)+1">Więcej</span></p><a href="/lista?strona=2" class="prz">»</a><a href="/models/ewa-lis/">Ewa Lis</a><a href="/studios/dobra-wytwornia/">Dobra Wytwórnia</a><div class="film-opis duzy"><p><b class="slowo">Długi</b> spacer brzegiem wody, a potem ognisko.</p></div></body>`,
};

(async () => {
  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 412, height: 900 } });
  await page.route('**/*', (r) => {
    const u = new URL(r.request().url());
    return r.request().isNavigationRequest() ? r.fulfill({ contentType: 'text/html; charset=utf-8', body: '<!doctype html>' + (pages[u.pathname] || '<p>nic</p>') }) : r.abort();
  });
  const run = (action) => page.evaluate(`window.__bgvsSite=${JSON.stringify(action)};\n${site}`);

  await page.goto(`${O}/`);
  const home = await run('home');
  check('strona główna', home, {
    ok: true, url: `${O}/`, origin: O, platform: 'wp', api: `${O}/wp-json/`, osd: `${O}/osd.xml`, action: `${O}/?s={q}`, input: true,
    index: { p: [`${O}/models/`], t: [`${O}/tags/`], s: [`${O}/wytw%C3%B3rnie/`], g: [`${O}/categories/`], c: [`${O}/channels/`] },
  });
  check('wysłanie', (await run('submit:dwa slowa')).ok, true);
  await page.waitForURL('**/szukaj/**', { timeout: 5000 }).catch(() => {});
  check('adres po wysłaniu', page.url(), `${O}/szukaj/?w=dwa+slowa`);

  await page.goto(`${O}/js/`);
  await run('submit:dwa slowa');
  await page.waitForURL('**/find/**', { timeout: 5000 }).catch(() => {});
  check('adres po Enterze', page.url(), `${O}/find/dwa%20slowa`);

  await page.goto(`${O}/models/`);
  check('spis', (await run('links')).links, names.map((n) => ({ u: `${O}/models/${slug(n)}/`, t: n })));

  await page.goto(`${O}/lista`);
  const pick = (kind) => page.evaluate(`window.__bgvsPickKind=${JSON.stringify(kind)};\n${picker}`);
  const tap = async (kind, selector) => { await pick(kind); await page.click(selector); return (await pick(kind)).picked; };
  const film = await tap('film', '.kloc img');
  check('wskazany film', [film.ok, film.count, film.sel], [true, 6, 'div.kloc']);
  const button = await tap('next', '.dalej');
  check('wskazany przycisk', [button.ok, button.count, await page.evaluate('window.klik || 0')], [true, 1, 0]);
  const link = await tap('next', '.prz');
  const person = await tap('person', 'a[href*="models"]');
  check('wskazana osoba', [person.ok, person.href, person.text], [true, `${O}/models/ewa-lis/`, 'Ewa Lis']);
  const studio = await tap('studio', 'a[href*="studios"]');
  check('wskazana wytwórnia', [studio.ok, studio.href], [true, `${O}/studios/dobra-wytwornia/`]);
  const desc = await tap('desc', '.slowo');
  check('wskazany opis', [desc.ok, desc.sel], [true, 'div.film-opis.duzy']);
  check('adres się nie zmienił', page.url(), `${O}/lista`);
  check('koniec wskazywania', (await pick('')).picked, null);

  const read = (hint) => page.evaluate(`window.__bgvsHint=${JSON.stringify(hint)};\n${extract}`);
  const hinted = await read({ card: film.sel, next: link.sel });
  check('filmy według wskazania', hinted.items.filter((x) => x.g === 0).length, 6);
  check('tytuł według wskazania', hinted.items[0].t, 'Opowieść numer 0');
  check('następna według wskazania', hinted.next, `${O}/lista?strona=2`);
  check('złe wskazanie nie psuje odczytu', (await read({ card: 'div[', next: ':::' })).items.length, (await read(null)).items.length);
  await page.evaluate(`window.__bgvsHint=${JSON.stringify({ next: button.sel })}; window.__bgvsAct='more'; window.__bgvsArg='';`);
  await page.evaluate(actions);
  check('klik we wskazany przycisk', await page.evaluate('window.klik || 0'), 1);

  await browser.close();
  if (failures.length) { console.error(failures.join('\n')); process.exit(1); }
  console.log('OK: opis strony, spisy, formularze i wskazywanie');
})();
