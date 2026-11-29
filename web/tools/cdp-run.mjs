// Dev tool: opens the browser build in headless Edge/Chrome over the DevTools protocol (no extension, no installs), prints the page's
// console, and saves screenshots. Node 22+ (global WebSocket).
//   node web/tools/cdp-run.mjs [--url http://127.0.0.1:8080/] [--seconds 120] [--shots out-prefix] [--every 20] [--eval "js"] [--out file (writes a string result)] [--click seconds] [--upload file] [--mobile 1 (phone emulation; steps tap:x,y hold:x,y,ms swipe:x1,y1,x2,y2)] [--profile seconds] [--gpu 1 (the real GPU instead of SwiftShader)]
import { spawn } from 'node:child_process';
import { writeFileSync, mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const args = Object.fromEntries(process.argv.slice(2).reduce((a, v, i, all) => (v.startsWith('--') ? [...a, [v.slice(2), all[i + 1]]] : a), []));
const url = args.url || 'http://127.0.0.1:8080/';
const seconds = Number(args.seconds || 120);
const every = Number(args.every || 0);
const shots = args.shots || '';
const browser = process.env.BROWSER || 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe';
const port = 9333;
const profile = args.userdata || mkdtempSync(join(tmpdir(), 'cdp-')); // --userdata <dir>: keep the browser profile between runs (IndexedDB, ...)

const proc = spawn(browser, [
  '--headless=new', `--remote-debugging-port=${port}`, `--user-data-dir=${profile}`, '--no-first-run', '--no-default-browser-check',
  ...(args.gpu ? ['--ignore-gpu-blocklist', '--enable-gpu', '--use-angle=d3d11'] : ['--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist', '--enable-webgl']), '--window-size=1280,720',
  '--autoplay-policy=no-user-gesture-required', 'about:blank',
], { stdio: 'ignore' });

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
let target;
for (let i = 0; i < 50 && !target; i++) {
  await sleep(300);
  try {
    const list = await (await fetch(`http://127.0.0.1:${port}/json`)).json();
    target = list.find((t) => t.type === 'page');
  } catch {}
}
if (!target) { console.error('no browser'); proc.kill(); process.exit(1); }

const ws = new WebSocket(target.webSocketDebuggerUrl);
await new Promise((r) => (ws.onopen = r));
let id = 0;
const pending = new Map();
const send = (method, params = {}, sessionId) => new Promise((res) => { const i = ++id; pending.set(i, res); ws.send(JSON.stringify({ id: i, method, params, ...(sessionId ? { sessionId } : {}) })); });
const t0 = Date.now();
const stamp = () => `[${((Date.now() - t0) / 1000).toFixed(1)}s]`;
ws.onmessage = (m) => {
  const d = JSON.parse(m.data);
  if (d.id && pending.has(d.id)) { pending.get(d.id)(d.result ?? d.error); pending.delete(d.id); return; }
  if (d.method === 'Runtime.consoleAPICalled') {
    const text = d.params.args.map((a) => a.value ?? a.description ?? a.type).join(' ');
    console.log(stamp(), d.params.type, text.slice(0, 400));
  } else if (d.method === 'Runtime.exceptionThrown') {
    const e = d.params.exceptionDetails;
    console.log(stamp(), 'EXCEPTION', (e.exception?.description || e.text || '').slice(0, 600));
  } else if (d.method === 'Log.entryAdded') {
    const e = d.params.entry;
    if (e.level !== 'verbose') console.log(stamp(), 'log', e.level, e.text.slice(0, 300), e.url || '');
  } else if (d.method === 'Page.fileChooserOpened' && args.upload) {
    send('DOM.setFileInputFiles', { files: [args.upload], backendNodeId: d.params.backendNodeId }).then(() => console.log(stamp(), 'file chosen', args.upload));
  } else if (d.method === 'Target.attachedToTarget') {
    // the engine's worker threads: their console (WebGL warnings come from there) is part of the report
    const sid = d.params.sessionId;
    send('Runtime.enable', {}, sid); send('Log.enable', {}, sid); send('Runtime.runIfWaitingForDebugger', {}, sid);
  } else if (d.method === 'Inspector.targetCrashed') {
    console.log(stamp(), 'TARGET CRASHED');
  }
};
await send('Runtime.enable'); await send('Log.enable'); await send('Page.enable');
await send('Target.setAutoAttach', { autoAttach: true, waitForDebuggerOnStart: false, flatten: true });
if (args.mobile) { // a phone: landscape 900x420, touch input, coarse pointer
  await send('Emulation.setDeviceMetricsOverride', { width: 900, height: 420, deviceScaleFactor: 2, mobile: true });
  await send('Emulation.setTouchEmulationEnabled', { enabled: true, maxTouchPoints: 5 });
  await send('Emulation.setEmitTouchEventsForMouse', { enabled: false });
}
if (args.upload) await send('Page.setInterceptFileChooserDialog', { enabled: true }); // --upload <file>: the next file chooser the page opens gets that file
await send('Page.navigate', { url });

let n = 0;
const shot = async (name) => {
  const r = await send('Page.captureScreenshot', { format: 'png' });
  if (r.data) { writeFileSync(`${name}.png`, Buffer.from(r.data, 'base64')); console.log(stamp(), 'screenshot', `${name}.png`); }
};
const end = Date.now() + seconds * 1000;
// --click <s>: a mouse click in the page's middle after that many seconds (the page starts the engine on a click)
const clickAt = args.click ? Date.now() + Number(args.click) * 1000 : Infinity;
let clicked = false;
// --profile <s>: a CPU profile of <s> seconds starting 20 s after the click (the game is running by then), summed by function (self time)
const profileSeconds = Number(args.profile || 0);
let profileStart = 0, profileDone = false;
// --script "<s>:key:Escape;<s>:click:640,360;<s>:move:300,200;<s>:down:ArrowLeft;<s>:up:ArrowLeft": timed input after the page loads
const steps = (args.script || '').split(';').filter(Boolean).map((x) => { const [t, kind, ...rest] = x.split(':'); const arg = rest.join(':'); return { at: Date.now() + Number(t) * 1000, kind, arg, done: false }; });
const KEYS = { Escape: 27, Enter: 13, Space: 32, ArrowLeft: 37, ArrowUp: 38, ArrowRight: 39, ArrowDown: 40 };
async function runStep(st) {
  if (st.kind === 'key' || st.kind === 'down' || st.kind === 'up') {
    const vk = KEYS[st.arg] || st.arg.toUpperCase().charCodeAt(0);
    const base = { key: st.arg, code: st.arg.length === 1 ? 'Key' + st.arg.toUpperCase() : st.arg, windowsVirtualKeyCode: vk, nativeVirtualKeyCode: vk };
    if (st.kind !== 'up') await send('Input.dispatchKeyEvent', { type: 'rawKeyDown', ...base });
    if (st.kind !== 'down') await send('Input.dispatchKeyEvent', { type: 'keyUp', ...base });
  } else if (st.kind === 'drag') {
    // drag:<css selector>,<from 0..1>,<to 0..1>: a mouse drag along an element's width (the element's box is read in the page)
    const [sel, a, b] = (st.arg || '').split(',');
    const r = (await send('Runtime.evaluate', { expression: `(() => { const r = document.querySelector(${JSON.stringify(sel)}).getBoundingClientRect(); return [r.left, r.top + r.height / 2, r.width]; })()`, returnByValue: true })).result.value;
    const x1 = r[0] + r[2] * Number(a), x2 = r[0] + r[2] * Number(b), y = r[1];
    await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x: x1, y });
    await send('Input.dispatchMouseEvent', { type: 'mousePressed', x: x1, y, button: 'left', buttons: 1, clickCount: 1 });
    const N = 20;
    for (let i = 1; i <= N; i++) {
      await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x: x1 + (x2 - x1) * i / N, y, button: 'left', buttons: 1 });
      await sleep(60);
      const v = (await send('Runtime.evaluate', { expression: "document.querySelector('#fpsLimit').value + '/' + document.querySelector('#fps').textContent", returnByValue: true })).result.value;
      if (i % 4 === 0) console.log(stamp(), 'drag', i + '/' + N, 'slider/fps =', v);
    }
    await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x: x2, y, button: 'left', buttons: 0, clickCount: 1 });
  } else if (st.kind === 'js') {
    // js:<expression>: runs in the page with user activation (no ';' inside)
    const r = await send('Runtime.evaluate', { expression: st.arg, userGesture: true, awaitPromise: true, returnByValue: true });
    console.log(stamp(), 'js ->', JSON.stringify(r.result && r.result.value));
  } else if (st.kind === 'tap' || st.kind === 'hold' || st.kind === 'swipe') {
    // tap:x,y  hold:x,y,ms  swipe:x1,y1,x2,y2[,ms]   (touch)
    const [x1, y1, a, b, c] = st.arg.split(',').map(Number);
    const pt = (x, y) => [{ x, y, id: 1 }];
    if (st.kind === 'swipe') {
      const n = 12, ms = c || 400;
      await send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: pt(x1, y1) });
      for (let i = 1; i <= n; i++) { await send('Input.dispatchTouchEvent', { type: 'touchMove', touchPoints: pt(x1 + (a - x1) * i / n, y1 + (b - y1) * i / n) }); await sleep(ms / n); }
      await send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
    } else {
      await send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: pt(x1, y1) });
      await sleep(st.kind === 'hold' ? (a || 600) : 90);
      await send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] });
    }
  } else if (st.kind === 'clickc') {
    // clickc:<fx>,<fy>: a click at a fraction of the canvas as it is displayed right now (the game resizes it while starting)
    const [fx, fy] = st.arg.split(',').map(Number);
    const r = (await send('Runtime.evaluate', { expression: "(() => { const r = document.getElementById('canvas').getBoundingClientRect(); return [r.left, r.top, r.width, r.height]; })()", returnByValue: true })).result.value;
    const x = r[0] + r[2] * fx, y = r[1] + r[3] * fy;
    await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x, y }); await sleep(300);
    await send('Input.dispatchMouseEvent', { type: 'mousePressed', x, y, button: 'left', buttons: 1, clickCount: 1 }); await sleep(150);
    await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x, y, button: 'left', buttons: 0, clickCount: 1 });
    console.log(stamp(), 'canvas', r.map(Math.round).join(','), 'clicked at', Math.round(x), Math.round(y));
  } else if (st.kind === 'dragxy') {
    // dragxy:x1,y1,x2,y2[,steps[,delayMs]]: a plain mouse drag between two points
    const [x1, y1, x2, y2, n = 20, delay = 60] = st.arg.split(',').map(Number);
    await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x: x1, y: y1 });
    await send('Input.dispatchMouseEvent', { type: 'mousePressed', x: x1, y: y1, button: 'left', buttons: 1, clickCount: 1 });
    for (let i = 1; i <= n; i++) {
      await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x: x1 + (x2 - x1) * i / n, y: y1 + (y2 - y1) * i / n, button: 'left', buttons: 1 });
      await sleep(delay);
    }
    await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x: x2, y: y2, button: 'left', buttons: 0, clickCount: 1 });
  } else if (st.kind === 'click' || st.kind === 'move') {
    const [x, y] = (st.arg || '640,360').split(',').map(Number);
    await send('Input.dispatchMouseEvent', { type: 'mouseMoved', x, y });
    if (st.kind === 'click') for (const type of ['mousePressed', 'mouseReleased']) { await send('Input.dispatchMouseEvent', { type, x, y, button: 'left', buttons: type === 'mousePressed' ? 1 : 0, clickCount: 1 }); if (type === 'mousePressed') await sleep(120); } // held 120 ms like a real click: the game reads input once per frame
  }
  console.log(stamp(), 'step', st.kind, st.arg);
}
let next = every ? Date.now() + every * 1000 : Infinity;
while (Date.now() < end) {
  await sleep(1000);
  if (profileSeconds && clicked && !profileStart && Date.now() >= clickAt + 20000) {
    await send('Profiler.enable'); await send('Profiler.setSamplingInterval', { interval: 500 }); await send('Profiler.start'); profileStart = Date.now();
    console.log(stamp(), 'profiling');
  }
  if (profileStart && !profileDone && Date.now() >= profileStart + profileSeconds * 1000) {
    profileDone = true;
    const { profile } = await send('Profiler.stop');
    const self = new Map(); const byId = new Map(profile.nodes.map((n) => [n.id, n]));
    const dt = profile.timeDeltas; let total = 0;
    profile.samples.forEach((id, i) => { const n = byId.get(id); const k = n.callFrame.functionName || '(anonymous)'; self.set(k, (self.get(k) || 0) + dt[i]); total += dt[i]; });
    // who calls the browser's clock: walk up from each sample in now/_emscripten_get_now to the first function that is not clock plumbing
    const parent = new Map(); for (const n of profile.nodes) for (const c of n.children || []) parent.set(c, n.id);
    const plumbing = /^(now|_emscripten_get_now|wasm-to-js|clock_gettime|__clock_gettime|emscripten_.*|\$?func\d+|.*clock.*|.*now.*)$/i;
    const callers = new Map();
    profile.samples.forEach((id, i) => {
      if (!/^(now|_emscripten_get_now)$/.test(byId.get(id).callFrame.functionName)) return;
      let cur = parent.get(id), depth = 0;
      while (cur && depth++ < 12 && plumbing.test(byId.get(cur).callFrame.functionName || '')) cur = parent.get(cur);
      const k = cur ? byId.get(cur).callFrame.functionName : '?';
      callers.set(k, (callers.get(k) || 0) + dt[i]);
    });
    const topCallers = [...callers.entries()].sort((a, b) => b[1] - a[1]).slice(0, 8);
    const top = [...self.entries()].sort((a, b) => b[1] - a[1]).slice(0, 30);
    console.log('--- CPU profile (self time, % of ' + (total / 1000).toFixed(0) + ' ms) ---');
    for (const [k, v] of top) console.log(((100 * v / total).toFixed(1) + '%').padStart(6), k);
    console.log('--- callers of the clock ---');
    for (const [k, v] of topCallers) console.log(((100 * v / total).toFixed(1) + '%').padStart(6), k);
  }
  for (const st of steps) if (!st.done && Date.now() >= st.at) { st.done = true; await runStep(st); }
  if (!clicked && Date.now() >= clickAt) {
    clicked = true;
    for (const type of ['mousePressed', 'mouseReleased']) await send('Input.dispatchMouseEvent', { type, x: Number(args.playx || 640), y: Number(args.playy || 520), button: 'left', clickCount: 1, pointerType: 'mouse' });
    console.log(stamp(), 'clicked');
  }
  if (shots && Date.now() >= next) { await shot(`${shots}-${String(++n).padStart(2, '0')}`); next += every * 1000; }
}
if (args.eval) { const r = await send('Runtime.evaluate', { expression: args.eval, returnByValue: true, awaitPromise: true }); const v = r.result?.value ?? r;
  if (args.out && typeof v === 'string') { writeFileSync(args.out, v); console.log('eval: wrote', args.out, v.length, 'chars'); } else console.log('eval:', JSON.stringify(v)); }
if (shots) await shot(`${shots}-final`);
proc.kill();
process.exit(0);
