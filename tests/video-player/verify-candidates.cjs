// Sprawdza, czy strona zgłasza długość i miejsce filmu, także z ramki. Od tego zależy, co otwiera Play.
// node verify-candidates.cjs
const { chromium } = require('playwright');
const { execFileSync } = require('child_process');
const fs = require('fs');
const os = require('os');
const path = require('path');

const script = fs.readFileSync(path.join(__dirname, '../../app/src/main/assets/JavaScript/video_takeover.js'), 'utf8');
const bridge = 'window.reports=[];window.ClintVideoBridge={state:function(){},candidates:function(j){reports.push(j)},detached:function(){}};';

(async () => {
  const file = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'candidates-')), 'f.webm');
  execFileSync('ffmpeg', ['-v', 'error', '-y', '-f', 'lavfi', '-i', 'color=red:s=320x240:d=90:r=2', '-c:v', 'libvpx', '-g', '2', file]);
  const data = fs.readFileSync(file).toString('base64');
  const browser = await chromium.launch({ args: ['--autoplay-policy=no-user-gesture-required'] });
  const failures = [];
  for (const framed of [false, true]) {
    const page = await browser.newPage({ viewport: { width: 800, height: 600 } });
    const video = '<body style="margin:0"><video muted width="640" height="360"></video></body>';
    await page.setContent(framed ? `<iframe width="700" height="400" srcdoc='${video}'></iframe>` : video);
    const frames = page.frames();
    for (const frame of frames) await frame.evaluate(bridge + script);
    await frames[frames.length - 1].evaluate(async (d) => {
      const v = document.querySelector('video');
      v.src = URL.createObjectURL(new Blob([Uint8Array.from(atob(d), (c) => c.charCodeAt(0))], { type: 'video/webm' }));
      await new Promise((r) => { v.onloadeddata = r; });
      v.currentTime = 42;
      await v.play();
    }, data);
    await page.waitForTimeout(3500);
    const last = await page.evaluate(() => JSON.parse(reports[reports.length - 1] || '[]'));
    const c = last[0] || {};
    if (last.length !== 1 || Math.abs(c.d - 90) > 1 || c.t < 43 || c.t > 47) failures.push(`${framed ? 'ramka' : 'strona'}: ${JSON.stringify(last)}`);
    await page.close();
  }
  // Ramka odtwarzacza wczytana od nowa (np. po reklamie): film z poprzedniej jej zawartości ma zniknąć ze zgłoszeń,
  // bo Play kazałby otworzyć film, którego już nie ma, i nic by się nie stało.
  {
    const page = await browser.newPage({ viewport: { width: 800, height: 600 } });
    await page.addInitScript(bridge + `addEventListener('DOMContentLoaded',function(){${script}});`);
    const player = '<body style="margin:0"><video muted width="640" height="360"></video></body>';
    await page.setContent('<iframe width="700" height="400"></iframe>');
    await page.evaluate(bridge + script);
    const load = async () => {
      await page.evaluate((h) => new Promise((r) => { const f = document.querySelector('iframe'); f.onload = r; f.srcdoc = h; }), player);
      return page.frames()[1];
    };
    const play = (frame) => frame.evaluate(async (d) => {
      const v = document.querySelector('video');
      v.src = URL.createObjectURL(new Blob([Uint8Array.from(atob(d), (c) => c.charCodeAt(0))], { type: 'video/webm' }));
      await new Promise((r) => { v.onloadeddata = r; });
      await v.play();
      HTMLVideoElement.prototype.requestFullscreen = function () { window.entered = true; return Promise.resolve(); };
    }, data);
    const last = () => page.evaluate(() => JSON.parse(reports[reports.length - 1] || '[]'));
    await play(await load());
    await page.waitForTimeout(700);
    if ((await last()).length !== 1) failures.push(`ramka przed zmianą: ${JSON.stringify(await last())}`);
    const second = await load();
    await page.waitForTimeout(700);
    if ((await last()).length !== 0) failures.push(`ramka po zmianie, bez filmu: ${JSON.stringify(await last())}`);
    await play(second);
    await page.waitForTimeout(700);
    const found = await last();
    if (found.length !== 1) failures.push(`ramka po zmianie, z filmem: ${JSON.stringify(found)}`);
    const id = (found[0] || {}).id;
    const entered = await second.evaluate((i) => { window.__clintVt.enter(i); return !!window.entered; }, id);
    if (!entered) failures.push('pierwszy zgłoszony film nie reaguje na otwarcie');
  }
  await browser.close();
  if (failures.length) { console.error(failures.join('\n')); process.exit(1); }
  console.log('OK');
})();
