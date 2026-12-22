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
  await browser.close();
  if (failures.length) { console.error(failures.join('\n')); process.exit(1); }
  console.log('OK');
})();
