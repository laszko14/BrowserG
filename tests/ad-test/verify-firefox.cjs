// Sprawdza „Test reklam i okien” w prawdziwym Firefoksie (ten sam silnik co GeckoView), bez telefonu.
// FIREFOX=/ścieżka/do/firefox node tests/ad-test/verify-firefox.cjs
const assert = require('assert');
const fs = require('fs');
const http = require('http');
const net = require('net');
const os = require('os');
const path = require('path');
const { spawn } = require('child_process');

const FIREFOX = process.env.FIREFOX;
if (!FIREFOX) { console.log('Pominięto: podaj FIREFOX=/ścieżka/do/firefox'); process.exit(0); }
const EXT = path.join(__dirname, '../../app/src/main/assets/clint-ext');
const wait = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

const messages = [];
const PAGES = {
  '/': (p) => `<!doctype html><title>x</title><body style="margin:0;height:2000px">
    <script src="http://skrypty.localhost:${p}/pop.js"></script>
    <script src="http://zablokowane.localhost:${p}/vast/tag.js"></script>
    <button id="play" style="position:absolute;left:50px;top:100px;width:200px;height:60px">Film</button>
    <a id="link" target="_blank" href="http://link.localhost:${p}/okno?token=tajne" style="position:absolute;left:50px;top:300px">zwykły link</a>
    <div id="nakladka" style="position:fixed;inset:0;z-index:99"></div>
    <div id="pasek" style="position:fixed;left:0;right:0;bottom:0;height:90px;background:#fc0;z-index:9">pasek</div>
    <iframe src="http://ramka.localhost:${p}/ramka" width="300" height="250" style="position:absolute;top:400px"></iframe>`,
  '/pop.js': (p) => `document.addEventListener("click", function () {
      var n = document.getElementById("nakladka");
      if (!n) return; n.remove();
      window.wynik = window.open("http://okno.localhost:${p}/okno?token=tajne", "_blank");
    }, true);
    setTimeout(function () { window.wynikSam = window.open("/samo"); }, 300);`,
  '/ramka': () => '<body>ramka',
  '/okno': () => '<body>okno',
  '/samo': () => '<body>samo'
};
const server = http.createServer((req, res) => {
  const name = req.url.split('?')[0];
  if (req.method === 'POST') {
    let body = '';
    req.on('data', (part) => { body += part; }).on('end', () => { messages.push(JSON.parse(body)); res.end(); });
    return;
  }
  const page = PAGES[name];
  // Surowa polityka strony nie może wyłączyć testu.
  res.writeHead(page ? 200 : 404, { 'content-type': name.endsWith('.js') ? 'text/javascript' : 'text/html; charset=utf-8',
    'content-security-policy': `script-src http://skrypty.localhost:${server.address().port} http://zablokowane.localhost:${server.address().port}` });
  res.end(page ? page(server.address().port) : '');
});

/** Najprostszy klient Marionette: polecenie i odpowiedź po kolei. */
function marionette(port) {
  const socket = net.connect(port, '127.0.0.1');
  let buffer = Buffer.alloc(0);
  let id = 0;
  const waiting = new Map();
  socket.on('error', () => {});
  socket.on('data', (part) => {
    buffer = Buffer.concat([buffer, part]);
    for (;;) {
      const colon = buffer.indexOf(':');
      if (colon < 0) return;
      const size = Number(buffer.subarray(0, colon));
      if (buffer.length < colon + 1 + size) return;
      const message = JSON.parse(buffer.subarray(colon + 1, colon + 1 + size));
      buffer = buffer.subarray(colon + 1 + size);
      if (!Array.isArray(message)) continue;
      const call = waiting.get(message[1]);
      waiting.delete(message[1]);
      if (message[2]) call.reject(new Error(JSON.stringify(message[2]).slice(0, 400)));
      else call.resolve(message[3]);
    }
  });
  return (name, params) => new Promise((resolve, reject) => {
    waiting.set(++id, { resolve, reject });
    const text = JSON.stringify([0, id, name, params || {}]);
    socket.write(Buffer.byteLength(text) + ':' + text);
  });
}

function extension(dir, id, permissions, files) {
  fs.mkdirSync(dir);
  const manifest = { manifest_version: 2, name: id, version: '1', browser_specific_settings: { gecko: { id } }, permissions, background: { scripts: files.scripts } };
  fs.writeFileSync(path.join(dir, 'manifest.json'), JSON.stringify(manifest));
  Object.entries(files.write).forEach(([name, text]) => fs.writeFileSync(path.join(dir, name), text));
  return dir;
}

(async () => {
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const port = server.address().port;
  const work = fs.mkdtempSync(path.join(os.tmpdir(), 'adtest-'));
  const profile = path.join(work, 'profile');
  fs.mkdirSync(profile);
  const mport = 2900 + Math.floor(Math.random() * 500);
  fs.writeFileSync(path.join(profile, 'user.js'), `user_pref("marionette.port", ${mport});user_pref("network.proxy.type", 0);user_pref("dom.disable_open_during_load", true);user_pref("network.dns.localDomains", "x.localhost");\n`);
  const read = (name) => fs.readFileSync(path.join(EXT, name), 'utf8');
  const own = extension(path.join(work, 'own'), 'test@browserg', ['webRequest', 'tabs', 'scripting', '<all_urls>'], {
    scripts: ['ad_test.js', 'bg.js'],
    write: {
      'ad_test.js': read('ad_test.js'), 'ad_test_page.js': read('ad_test_page.js'), 'ad_test_scan.js': read('ad_test_scan.js'),
      'bg.js': `ClintAdTest.start(function (m) { fetch("http://127.0.0.1:${port}/", { method: "POST", body: JSON.stringify(m) }); });
        browser.webRequest.onBeforeRequest.addListener(function () { ClintAdTest.stop(); return {}; }, { urls: ["*://koniec.localhost/*"] });`
    }
  });
  const blocker = extension(path.join(work, 'blocker'), 'bloker@browserg', ['webRequest', 'webRequestBlocking', '<all_urls>'], {
    scripts: ['bg.js'],
    write: { 'bg.js': 'browser.webRequest.onBeforeRequest.addListener(function () { return { cancel: true }; }, { urls: ["*://zablokowane.localhost/*"] }, ["blocking"]);' }
  });
  const firefox = spawn(FIREFOX, ['--marionette', '--headless', '--no-remote', '--profile', profile], { stdio: 'ignore', env: Object.assign({}, process.env, { MOZ_DISABLE_CONTENT_SANDBOX: '1', HOME: work }) });
  try {
    for (let i = 0; i < 60; i++) {
      const open = await new Promise((resolve) => { const s = net.connect(mport, '127.0.0.1', () => { s.destroy(); resolve(true); }).on('error', () => resolve(false)); });
      if (open) break;
      await wait(500);
    }
    const run = marionette(mport);
    await run('WebDriver:NewSession', { capabilities: { alwaysMatch: {} } });
    await run('Addon:Install', { path: blocker, temporary: true });
    await run('Addon:Install', { path: own, temporary: true });
    for (let i = 0; i < 40 && !messages.some((m) => m.ready); i++) await wait(250);
    assert.deepStrictEqual(messages.filter((m) => m.ready), [{ k: 'adtest', ready: true }]);

    const home = (await run('WebDriver:GetWindowHandle')).value;
    await run('WebDriver:Navigate', { url: `http://strona.localhost:${port}/` });
    await wait(1500);
    const evaluate = async (script) => (await run('WebDriver:ExecuteScript', { script, args: [] })).value;
    const click = async (x, y) => run('WebDriver:PerformActions', { actions: [{ type: 'pointer', id: 'p', parameters: { pointerType: 'touch' }, actions: [
      { type: 'pointerMove', x, y, duration: 0 }, { type: 'pointerDown', button: 0 }, { type: 'pointerUp', button: 0 }] }] });
    await click(150, 130);
    await wait(1000);
    await run('WebDriver:SwitchToWindow', { handle: home });
    await click(80, 310);
    await wait(4000);
    await run('WebDriver:SwitchToWindow', { handle: home });
    const windows = (await run('WebDriver:GetWindowHandles')).length;

    const notes = messages.flatMap((m) => m.notes || []);
    const requests = messages.flatMap((m) => m.net || []);
    if (process.env.SHOW) console.log(JSON.stringify({ notes, requests, windows }, null, 1));
    const opens = notes.filter((n) => n.t === 'open');
    const taps = notes.filter((n) => n.t === 'tap');
    assert.deepStrictEqual(opens.map((n) => [n.host, n.how, !!n.touch, !!n.refused, n.scripts[0]]), [
      ['strona.localhost', 'window.open', false, true, 'skrypty.localhost/pop.js'],
      ['okno.localhost', 'window.open', true, false, 'skrypty.localhost/pop.js']
    ]);
    assert(taps[0].layer === 'div#nakladka' && taps[0].share >= 95 && taps[0].under === 'button', 'nakładka: ' + JSON.stringify(taps[0]));
    assert(taps[1].link === 'link.localhost' && taps[1].blank && !taps[1].layer, 'link: ' + JSON.stringify(taps[1]));
    assert(taps[0].at <= opens[1].at, 'dotknięcie przed oknem');
    assert(notes.some((n) => n.t === 'hook' && n.type === 'click' && n.scripts[0] === 'skrypty.localhost/pop.js'));
    assert(notes.some((n) => n.t === 'ad' && n.kind === 'frame' && n.host === 'ramka.localhost' && n.w >= 300 && n.w <= 304));
    assert(notes.some((n) => n.t === 'ad' && n.kind === 'float' && n.el === 'div#pasek' && n.place === 'bottom'));
    assert(notes.some((n) => n.t === 'ad' && n.kind === 'clear' && n.el === 'div#nakladka'));
    const blocked = requests.filter((r) => r.host === 'zablokowane.localhost').pop();
    assert(blocked && blocked.blocked >= 1 && blocked.blocked === blocked.all && blocked.video, 'zablokowane: ' + JSON.stringify(requests));
    assert.strictEqual(requests.filter((r) => r.host === 'skrypty.localhost').pop().blocked, 0);
    assert(!JSON.stringify(messages).includes('tajne'), 'parametry adresu nie mogą wyjść ze strony');
    assert(/native code/.test(await evaluate('return String(window.wrappedJSObject ? window.wrappedJSObject.open : window.open)')));

    // Po zakończeniu nowe strony są czyste.
    await run('WebDriver:Navigate', { url: `http://koniec.localhost:${port}/okno` });
    await wait(800);
    assert(messages.some((m) => m.done));
    const before = messages.length;
    await run('WebDriver:Navigate', { url: `http://strona.localhost:${port}/` });
    await wait(1500);
    assert.strictEqual(messages.length, before);
    console.log('OK: test reklam i okien w ' + path.basename(FIREFOX));
  } finally {
    firefox.kill('SIGKILL');
    server.close();
    await wait(300);
    fs.rmSync(work, { recursive: true, force: true });
  }
  process.exit(0);
})().catch((e) => { console.error(e); process.exit(1); });
