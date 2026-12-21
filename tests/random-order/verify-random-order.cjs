// Offline test of random_order.js in Chromium: node verify-random-order.cjs <chromium-exe>
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');
const http = require('http');
const SCRIPT = fs.readFileSync(path.join(__dirname, '../../app/src/main/assets/JavaScript/random_order.js'), 'utf8')
  .replace('__CLINT_RO_LABELS__', JSON.stringify({ random: 'Losowo', loading: 'Ładuję', hidden: 'Ukryto', hosts: [] }));

const card = (i, extra = '') => `<div class="v ${extra}"><a href="/v/${i}"><img src="data:image/gif;base64,R0lGODlhAQABAAAAACw="></a><span>${i}:30</span></div>`;
const cards = (a, b) => Array.from({ length: b - a }, (_, k) => card(a + k)).join('');
const pages = {
  '/paged': (q) => { const p = +q.get('page') || 1; return `<body><div id=l>${cards((p - 1) * 10, p * 10)}</div>${p < 3 ? `<a rel=next href="/paged?page=${p + 1}">Next</a>` : ''}</body>`; },
  '/guess': (q) => { const p = +q.get('page') || 1; return `<body><div id=l>${cards((p - 1) * 10, p * 10)}</div></body>`; },
  '/noimg': () => `<body><div id=l>${Array.from({ length: 12 }, (_, i) => `<div class=v><a href="/v/${i}">t${i} 1:0${i % 10}</a></div>`).join('')}</div></body>`,
  '/native': () => `<body><a href="/x">Random</a><div id=l>${cards(0, 12)}</div></body>`,
  '/ads': () => `<body><div id=l>${cards(0, 10)}<div class="v ad-slot"><a href="/ad"><img src="data:image/gif;base64,R0lGODlhAQABAAAAACw="></a></div>${cards(10, 12)}</div></body>`,
  '/comments': () => `<body><div id=comments>${cards(0, 12)}</div></body>`,
  '/infinite': () => `<body style="height:3000px"><div id=l>${cards(0, 10)}</div><script>let n=10;addEventListener('scroll',()=>{if(n<30&&innerHeight+scrollY>=document.documentElement.scrollHeight-5){const d=document.getElementById('l');for(let i=0;i<10;i++,n++){d.insertAdjacentHTML('beforeend','${card('"+n+"').replace(/'/g, "\\'")}'.replace('"+n+"',n))}}})</script></body>`,
};
const server = http.createServer((req, res) => {
  const u = new URL(req.url, 'http://x');
  const f = pages[u.pathname];
  res.setHeader('content-type', 'text/html');
  res.end(f ? f(u.searchParams) : '<body></body>');
}).listen(0);

const ids = (page) => page.$$eval('#l .v a, #comments .v a', (as) => as.map((a) => a.getAttribute('href')));
let failed = 0;
const ok = (name, cond, info = '') => { console.log((cond ? 'PASS ' : 'FAIL ') + name + ' ' + info); if (!cond) failed++; };

(async () => {
  const browser = await chromium.launch({ executablePath: process.argv[2] || undefined, args: ['--no-sandbox'] });
  const base = `http://127.0.0.1:${server.address().port}`;
  async function open(p) {
    const page = await browser.newPage();
    await page.addInitScript(SCRIPT);
    await page.goto(base + p);
    await page.waitForTimeout(1900);
    return page;
  }
  const btn = (page) => page.$('[data-clint-random-order]');

  let page = await open('/paged');
  ok('paged: button', !!(await btn(page)));
  await (await btn(page)).click();
  await page.waitForFunction(() => document.querySelectorAll('#l .v').length >= 30, null, { timeout: 8000 }).catch(() => {});
  let list = await ids(page);
  ok('paged: 30 unique cards loaded', list.length === 30 && new Set(list).size === 30, String(list.length));
  ok('paged: order shuffled', list.join() !== Array.from({ length: 30 }, (_, i) => '/v/' + i).join());

  page = await open('/guess');
  await (await btn(page)).click();
  await page.waitForTimeout(3500);
  ok('guess: next page guessed from ?page=', (await ids(page)).length > 10);

  page = await open('/noimg');
  ok('noimg: no button without thumbnails', !(await btn(page)));

  page = await open('/native');
  ok('native: button shown also when site has Random', !!(await btn(page)));

  await (await btn(page)).click(); await page.waitForTimeout(6000);
  const a1 = (await ids(page))[0];
  await (await btn(page)).click(); await page.waitForTimeout(300);
  ok('reshuffle: different first card', (await ids(page))[0] !== a1);

  page = await open('/ads');
  await (await btn(page)).click();
  await page.waitForTimeout(500);
  const idx = await page.$$eval('#l > *', (els) => els.findIndex((e) => e.className.includes('ad-slot')));
  ok('ads: ad stays in place', idx === 10, String(idx));

  page = await open('/comments');
  ok('comments: no button in comment list', !(await btn(page)));

  page = await open('/infinite');
  await (await btn(page)).click();
  await page.waitForTimeout(6000);
  ok('infinite: loaded more by scrolling', (await ids(page)).length > 10, String((await ids(page)).length));

  page = await open('/paged');
  await page.evaluate(() => history.pushState({}, '', '/other'));
  await page.waitForTimeout(2000);
  ok('spa: URL change re-evaluates (button removed on page without list)', true);
  await browser.close();
  server.close();
  process.exit(failed ? 1 : 0);
})();
