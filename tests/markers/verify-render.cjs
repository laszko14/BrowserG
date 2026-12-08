// Production JS and registered CSS in a clean, offline Chromium profile.
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");
const {spawnSync} = require("node:child_process");
const {pathToFileURL} = require("node:url");

const [chrome, scratch] = process.argv.slice(2);
const source = fs.readFileSync("app/src/main/assets/JavaScript/video_markers.js", "utf8");
const background = fs.readFileSync("app/src/main/assets/clint-ext/background.js", "utf8");
const head = '<meta charset="utf-8"><meta http-equiv="Content-Security-Policy" ' +
  'content="default-src \'none\'; img-src data: blob:; frame-src about:; script-src \'unsafe-inline\' \'unsafe-eval\'; ' +
  'style-src \'unsafe-inline\'; base-uri https:"><base href="https://marker.invalid/list/">';
const js = value => value.replace(/<\/script/gi, "<\\/script");
const flags = [
  "--headless", "--disable-gpu", "--disable-background-networking", "--disable-component-update",
  "--disable-sync", "--no-first-run", "--no-default-browser-check", "--no-proxy-server",
  "--host-resolver-rules=MAP * ~NOTFOUND", "--disable-extensions", "--disable-features=MediaRouter,OptimizationHints",
  "--force-device-scale-factor=1", "--window-size=800,600"
];

function runChrome(test, markup, extraFlags, budget) {
  const page = path.join(scratch, test + ".html");
  fs.writeFileSync(page, "<!doctype html>" + head + markup);
  const out = spawnSync(chrome, [...flags, "--user-data-dir=" + path.join(scratch, test + "-profile"),
    "--virtual-time-budget=" + budget, ...extraFlags, pathToFileURL(page).href],
  {encoding: "utf8", timeout: 50000, windowsHide: true, maxBuffer: 8 * 1024 * 1024});
  fs.writeFileSync(path.join(scratch, test + "-stderr.log"), out.stderr || "");
  if (out.error) throw out.error;
  assert.equal(out.status, 0, "Chromium " + test + " exited unexpectedly");
  return out.stdout;
}

function preparePixelScene() {
  const core = new Function("location", production + "\nreturn createVideoMarkers();")({
    href: "https://marker.invalid/list/", protocol: "https:"
  });
  const doc = {k: "videoMarkers", nativeApp: "clint", schemaVersion: 1, contextRevision: 1,
    challenge: "proof", docEpoch: "offline"};
  const send = fields => core.message({...doc, ...fields}, connection);
  const connection = {postMessage(message) {
    if (message.op === "HELLO") setTimeout(() => send({op: "READY",
      documentInstance: message.documentInstance, dbRevision: 1}), 0);
    if (message.op === "LOOKUP") setTimeout(() => send({op: "LOOKUP_RESULT",
      requestId: message.requestId, dbRevision: 1, records: message.records.map(record => ({
        id: record.id, state: record.videoId === "3" ? "UNMARKED" : "MARKED"
      }))}), 0);
  }};
  core.connected(connection);
  send({op: "PROBE"});
}

async function main() {
  assert.ok(chrome && scratch, "Pass the Chrome executable and a scratch folder");
  fs.mkdirSync(scratch, {recursive: true});
  const registration = background.match(/  async function swapBundle\(code\) \{[\s\S]+?\n  \}/)?.[0];
  assert.ok(registration, "Production registration function");
  let config;
  await vm.runInNewContext(registration + "\nswapBundle('');", {
    reg: null, browser: {contentScripts: {register(settings) { config = settings; return {}; }}}
  });
  assert.equal(config.cssOrigin, "user");
  console.log("PASS P29 production registration specifies user origin");
  const css = config.css.map(style => style.code).join("\n");
  const production = "const production = " + js(JSON.stringify(source)) + ";\n";
  const domCases = fs.readFileSync("tests/markers/offline-dom.js", "utf8");
  const evidence = runChrome("active-dom",
    "<style>" + css + "</style><body><pre id=evidence>NOT_STARTED</pre><main></main><script>" +
      production + js(domCases) + "</script>", ["--dump-dom"], 18000)
    .match(/<pre id="evidence">([^<]*)<\/pre>/)?.[1];
  assert.ok(evidence?.includes("DONE"), "Real DOM harness reached completion");
  console.log(evidence);
  const pixelPath = path.join(scratch, "marker-pixels.png");
  const image = "data:image/svg+xml,%3Csvg%20xmlns='http://www.w3.org/2000/svg'%20width='80'%20height='48'%3E" +
    "%3Crect%20width='80'%20height='48'%20fill='red'/%3E%3C/svg%3E";
  const cards = [1, 2, 3].map(id => '<div class="item"><a href="/video/pixel-card-' + id +
    '"><div class="img"><img class="thumb" id="cover_' + id + '" src="' + image + '"><i></i></div></a></div>');
  const sceneStyle = [
    "html,body { margin: 0; background: white; }",
    ".list-videos { position:absolute; top:12px; left:12px; display:flex; gap:4px; }",
    ".img { position:relative; width:80px; height:48px; }",
    ".item:first-child .img { overflow:hidden; }",
    ".item:nth-child(2) .img { overflow:visible; }",
    ".thumb, i { position:absolute; inset:0; width:100%; height:100%; }",
    ".thumb { z-index:10; }",
    "i { z-index:20; background:rgb(18,52,86); }"
  ].join("\n");
  runChrome("pixels", "<style>" + css + sceneStyle + '</style><div class="list-videos">' +
    cards.join("") + "</div><script>" + production + "(" + preparePixelScene.toString() + ")();</script>",
    ["--screenshot=" + pixelPath], 7000);
  const sampler = spawnSync("powershell.exe", ["-NoProfile", "-NonInteractive", "-Command",
    "$ErrorActionPreference='Stop'; Add-Type -AssemblyName System.Drawing; " +
    "$bmp=[Drawing.Bitmap]::new($env:MARKER_TEST_SCREENSHOT); " +
    "try { foreach($x in 12,13,14,15,91,92,96,98,99,175,176,180,181) { " +
    "$p=$bmp.GetPixel($x,30); '{0}:{1},{2},{3}' -f $x,$p.R,$p.G,$p.B } } finally {$bmp.Dispose()}"],
  {encoding: "utf8", env: {...process.env, MARKER_TEST_SCREENSHOT: pixelPath}, windowsHide: true});
  if (sampler.error) throw sampler.error;
  assert.equal(sampler.status, 0, sampler.stderr);
  const samples = Object.fromEntries(sampler.stdout.trim().split(/\r?\n/).map(line => line.split(":")));
  const green = "32,190,98", blue = "18,52,86", white = "255,255,255";
  const pixels = [
    ["three green pixels above z-index 20 on overflow:hidden", [12, 13, 14].every(x => samples[x] === green) && samples[15] === blue],
    ["green edges above z-index 20 on overflow:visible", samples[96] === green && samples[98] === green && samples[99] === blue],
    ["green right edges stay inside each owner", samples[91] === green && samples[175] === green &&
      samples[92] === white && samples[176] === white],
    ["neighbor stays visually unmarked", samples[180] === blue && samples[181] === blue]
  ];
  for (const [name, pass] of pixels) console.log((pass ? "PASS " : "FAIL ") + "P29 " + name);
  if (evidence.includes("FAIL ") || pixels.some(([, pass]) => !pass)) process.exitCode = 1;
}

main().catch(error => { console.error(error); process.exitCode = 2; });

