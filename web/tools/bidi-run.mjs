// Dev tool: opens a page in headless Firefox over WebDriver BiDi (Firefox no longer speaks CDP), waits, prints the page's console errors, evaluates an
// expression and saves a screenshot. Node 22+ (global WebSocket, fetch). Uses the dev server's data (web/serve.py --data), no file chooser.
//   node web/tools/bidi-run.mjs --url "http://127.0.0.1:8085/?game=hp2&autoplay=1&noreload=1" [--seconds 60] [--shot out.png] [--eval "js"]
//     [--script "20:tap:x,y;30:swipe:x1,y1,x2,y2,ms;40:hold:x,y,ms" (touch input)] [--grep "regex of console lines to print"]
import { spawn, spawnSync } from 'node:child_process';
import { mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';

const args = Object.fromEntries(process.argv.slice(2).reduce((a, v, i, all) => (v.startsWith('--') ? [...a, [v.slice(2), all[i + 1]]] : a), []));
const firefox = process.env.FIREFOX || 'C:/Program Files/Mozilla Firefox/firefox.exe';
const port = 9444, profile = mkdtempSync(join(tmpdir(), 'ff-'));
const seconds = Number(args.seconds || 60);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

writeFileSync(join(profile, 'user.js'), [
  'user_pref("media.autoplay.default", 0);', 'user_pref("media.autoplay.blocking_policy", 0);',
  'user_pref("webgl.force-enabled", true);', 'user_pref("dom.w3c_touch_events.enabled", 1);', 'user_pref("browser.shell.checkDefaultBrowser", false);',
].join('\n'));
const proc = spawn(firefox, ['--headless', '--no-remote', '-profile', profile, `--remote-debugging-port=${port}`, '--width=1280', '--height=720', 'about:blank'], { stdio: 'ignore' });

let ws, id = 0;
const pending = new Map(), logs = [];
for (let i = 0; i < 60 && !ws; i++) {
  await sleep(500);
  try {
    const s = new WebSocket(`ws://127.0.0.1:${port}/session`);
    await new Promise((res, rej) => { s.onopen = res; s.onerror = rej; });
    ws = s;
  } catch (e) {}
}
if (!ws) { console.log('could not reach Firefox BiDi'); if (process.platform === 'win32') spawnSync('taskkill', ['/PID', String(proc.pid), '/T', '/F']); else proc.kill(); process.exit(1); }
ws.onmessage = (m) => {
  const d = JSON.parse(m.data);
  if (d.id && pending.has(d.id)) { pending.get(d.id)(d); pending.delete(d.id); }
  else if (d.method === 'log.entryAdded') logs.push(`${d.params.level} ${d.params.text}`.slice(0, 240));
};
const send = (method, params = {}) => new Promise((res) => { const i = ++id; pending.set(i, res); ws.send(JSON.stringify({ id: i, method, params })); });

console.log('session:', JSON.stringify((await send('session.new', { capabilities: { alwaysMatch: {} } })).result?.capabilities?.browserVersion));
await send('session.subscribe', { events: ['log.entryAdded'] });
const tree = await send('browsingContext.getTree', {});
const context = tree.result.contexts[0].context;
await send('browsingContext.navigate', { context, url: args.url, wait: 'none' });
// touch steps: t:tap:x,y  t:hold:x,y,ms  t:swipe:x1,y1,x2,y2[,ms]
const touch = async (kind, a) => {
  const [x1, y1, x2, y2, ms] = a;
  const move = (x, y, d = 0) => ({ type: 'pointerMove', x: Math.round(x), y: Math.round(y), origin: 'viewport', duration: Math.round(d) });
  let acts;
  if (kind === 'swipe') {
    const n = 8, total = ms || 400, steps = [];
    for (let i = 1; i <= n; i++) steps.push(move(x1 + (x2 - x1) * i / n, y1 + (y2 - y1) * i / n, total / n));
    acts = [move(x1, y1), { type: 'pointerDown', button: 0 }, ...steps, { type: 'pointerUp', button: 0 }];
  } else {
    acts = [move(x1, y1), { type: 'pointerDown', button: 0 }, { type: 'pause', duration: kind === 'hold' ? (x2 || 600) : 90 }, { type: 'pointerUp', button: 0 }];
  }
  const r = await send('input.performActions', { context, actions: [{ type: 'pointer', id: 'finger', parameters: { pointerType: 'touch' }, actions: acts }] });
  if (r.error) console.log('touch error:', JSON.stringify(r.error).slice(0, 200));
};
const steps = (args.script || '').split(';').filter(Boolean).map((x) => { const [t, kind, ...rest] = x.split(':'); return { at: Number(t) * 1000, kind, a: rest.join(':').split(',').map(Number) }; });
const t0 = Date.now();
for (const st of steps) {
  const wait = st.at - (Date.now() - t0);
  if (wait > 0) await sleep(wait);
  await touch(st.kind, st.a);
  console.log(`[${((Date.now() - t0) / 1000).toFixed(1)}s] ${st.kind} ${st.a.join(',')}`);
}
await sleep(Math.max(0, seconds * 1000 - (Date.now() - t0)));
const evalJs = async (expression) => {
  const r = await send('script.evaluate', { expression, target: { context }, awaitPromise: true, resultOwnership: 'none' });
  return r.result?.result?.value ?? JSON.stringify(r.result || r.error || r);
};
console.log('eval:', await evalJs(args.eval || "document.getElementById('fps').textContent"));
const shot = await send('browsingContext.captureScreenshot', { context });
if (shot.result?.data && args.shot) { writeFileSync(args.shot, Buffer.from(shot.result.data, 'base64')); console.log('screenshot', args.shot); }
const re = new RegExp(args.grep || 'error|abort|fatal|unsupported|not supported', 'i');
for (const l of logs.filter((x) => re.test(x)).slice(0, 40)) console.log('log:', l);
// Firefox starts child processes: end the whole tree (only the one this run started)
if (process.platform === 'win32') spawnSync('taskkill', ['/PID', String(proc.pid), '/T', '/F']); else proc.kill();
process.exit(0);
