// Sprawdza ambient odtwarzacza: kolory pasów, nienaruszony film, ukryte sterowanie strony, seek, obrót i wyłączanie.
// Film testowy robi ffmpeg. node verify-ambient.cjs [katalog na zrzuty]
const { chromium } = require('playwright');
const { execFileSync } = require('child_process');
const fs = require('fs');
const os = require('os');
const path = require('path');

const js = (f) => fs.readFileSync(path.join(__dirname, '../../app/src/main/assets/JavaScript', f), 'utf8');
const failures = [];
const near = (name, got, want, by = 45) => { if (got.some((v, i) => Math.abs(v - want[i]) > by)) failures.push(`${name}: jest ${got}, ma być ok. ${want}`); };
const check = (name, got, want) => { if (JSON.stringify(got) !== JSON.stringify(want)) failures.push(`${name}: jest ${JSON.stringify(got)}, ma być ${JSON.stringify(want)}`); };

(async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'ambient-'));
  const file = path.join(dir, 'f.webm');
  // Lewa połowa czerwona, prawa niebieska; po 2 s zielona i żółta.
  const part = (a, b, n) => `color=${a}:s=320x480:d=2:r=15[a${n}];color=${b}:s=320x480:d=2:r=15[b${n}];[a${n}][b${n}]hstack[v${n}]`;
  execFileSync('ffmpeg', ['-v', 'error', '-y', '-filter_complex', `${part('red', 'blue', 0)};${part('lime', 'yellow', 1)};[v0][v1]concat=n=2:v=1[o]`, '-map', '[o]', '-c:v', 'libvpx', '-g', '15', file]);
  const data = fs.readFileSync(file).toString('base64');
  const browser = await chromium.launch({ args: ['--autoplay-policy=no-user-gesture-required'] });
  const errors = [];
  const open = async (width, height) => {
    const page = await browser.newPage({ viewport: { width, height } });
    page.on('pageerror', (e) => errors.push(String(e)));
    await page.setContent('<body style="margin:0"><div id="box"><video muted></video><p id="ui" style="position:fixed;left:0;top:0;width:100%;height:60px;background:white;z-index:9">panel strony</p></div></body>');
    await page.evaluate(`window.ClintVideoBridge={state:function(){},candidates:function(){},detached:function(){}};${js('video_ambient.js')}\n${js('video_takeover.js')}`);
    await page.evaluate(async (d) => {
      const v = document.querySelector('video');
      v.src = URL.createObjectURL(new Blob([Uint8Array.from(atob(d), (c) => c.charCodeAt(0))], { type: 'video/webm' }));
      await new Promise((r) => { v.onloadeddata = r; });
    }, data);

    const shot = async (name) => {
      const png = await page.screenshot();
      if (process.argv[2]) fs.writeFileSync(path.join(process.argv[2], `${name}.png`), png);
      return (points) => page.evaluate(async ([b, ps]) => {
        const i = new Image(); i.src = 'data:image/png;base64,' + b; await i.decode();
        const c = document.createElement('canvas'); c.width = i.width; c.height = i.height;
        const g = c.getContext('2d'); g.drawImage(i, 0, 0);
        return ps.map(([x, y]) => Array.from(g.getImageData(x, y, 1, 1).data).slice(0, 3));
      }, [png.toString('base64'), points]);
    };
    const settle = () => page.waitForTimeout(700);
    const cmd = (c, x) => page.evaluate(([a, b]) => window.__clintVt.cmd(a, b), [c, x]);
    const layers = () => page.evaluate(() => document.querySelectorAll('[data-clint-ambient]').length);
    return { page, shot, settle, cmd, layers };
  };

  const { page, shot, settle, cmd, layers } = await open(1000, 480);
  for (const target of ['video', '#box']) {
    await page.evaluate((s) => { const v = document.querySelector('video'); v.pause(); v.currentTime = 1; return document.querySelector(s).requestFullscreen(); }, target);
    await cmd('ambient', false);
    await settle();
    let px = await (await shot(`wyl-${target.slice(-3)}`))([[20, 240], [980, 240], [20, 20]]);
    px.forEach((p, i) => near(`${target} bez ambientu ${i}`, p, [0, 0, 0]));
    await cmd('ambient', true);
    await settle();
    // Film ma 640 x 480 w środku, pasy po 180 px.
    px = await (await shot(`wl-${target.slice(-3)}`))([[20, 240], [176, 240], [184, 240], [816, 240], [824, 240], [980, 20]]);
    [[255, 0, 0], [255, 0, 0], [255, 0, 0], [0, 0, 255], [0, 0, 255], [0, 0, 255]].forEach((w, i) => near(`${target} ambient ${i}`, px[i], w));
    await cmd('seek', 3);
    await settle();
    px = await (await shot(`seek-${target.slice(-3)}`))([[20, 240], [980, 240]]);
    near(`${target} po przewinięciu lewy`, px[0], [0, 255, 0]);
    near(`${target} po przewinięciu prawy`, px[1], [255, 255, 0]);

    await cmd('fit', 'cover');
    check(`${target} powiększenie bez pasów`, await page.evaluate(() => document.querySelectorAll('[data-clint-ambient] canvas').length), 0);
    await cmd('fit', 'fit');
    check(`${target} pasy wracają`, await page.evaluate(() => document.querySelectorAll('[data-clint-ambient] canvas').length), 2);
    await cmd('seek', 1);
    await cmd('play', 0);
    await page.waitForTimeout(1600);
    px = await (await shot(`gra-${target.slice(-3)}`))([[20, 240]]);
    near(`${target} w trakcie grania`, px[0], [0, 255, 0]);
    check(`${target} jedna warstwa`, await layers(), 1);
    await cmd('ambient', false);
    check(`${target} po wyłączeniu`, await layers(), 0);
    await cmd('ambient', true);
    await page.evaluate(() => Document.prototype.exitFullscreen.call(document));
    await settle();
    check(`${target} po wyjściu`, await layers(), 0);
  }

  // Telefon w pionie: pasy po 320 px u góry i na dole, każdy z dwiema połowami.
  const tall = await open(480, 1000);
  await tall.page.evaluate(() => { document.querySelector('video').currentTime = 3; return document.querySelector('video').requestFullscreen(); });
  await tall.settle();
  await tall.cmd('ambient', true);
  await tall.settle();
  const tallPx = await (await tall.shot('pion'))([[60, 20], [420, 20], [60, 980], [420, 980], [60, 500]]);
  [[0, 255, 0], [255, 255, 0], [0, 255, 0], [255, 255, 0], [0, 255, 0]].forEach((w, n) => near(`pion ${n}`, tallPx[n], w));

  check('błędy strony', errors, []);
  await browser.close();
  fs.rmSync(dir, { recursive: true });
  if (failures.length) { console.error(failures.join('\n')); process.exit(1); }
  console.log('Ambient: OK');
})();
