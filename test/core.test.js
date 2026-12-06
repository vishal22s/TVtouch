// Run: node test/core.test.js  — checks calibration maths and the 2-second hold logic from index.html
const fs = require('fs'), assert = require('assert');
const html = fs.readFileSync(__dirname + '/../app/src/main/assets/index.html', 'utf8');
const core = html.split('// CORE-START')[1].replace(/^.*\n/, '').split('// CORE-END')[0];
const { TARGETS, fromFlat, toFlat, homography, applyH, makeDwell, brightBox, blobCenter, fitHomography, handPose, makeGestures } = new Function(core + 'return {TARGETS, fromFlat, toFlat, homography, applyH, makeDwell, brightBox, blobCenter, fitHomography, handPose, makeGestures};')();
const near = (a, b) => assert(Math.abs(a - b) < 1e-6, `${a} != ${b}`);

// A tilted, perspective-skewed view of the TV, like a camera off to one side.
const cam = [[0.30, 0.20], [0.75, 0.28], [0.70, 0.70], [0.32, 0.80]];
const H = homography(cam, TARGETS);
cam.forEach(([x, y], i) => { const [u, v] = applyH(H, x, y); near(u, TARGETS[i][0]); near(v, TARGETS[i][1]); });
const [cu, cv] = applyH(H, ...applyH(homography(TARGETS, cam), 0.5, 0.5)); near(cu, 0.5); near(cv, 0.5);
assert.strictEqual(homography([[0, 0], [1, 1], [2, 2], [3, 3]], TARGETS), null, 'collinear points rejected');

const d = makeDwell(2000, 0.025, 9 / 16);
assert.strictEqual(d(0.5, 0.5, 0).p, 0);
assert(!d(0.51, 0.5, 1000).click && Math.abs(d(0.505, 0.5, 1000).p - 0.5) < 1e-9, 'small shake keeps counting');
let r = d(0.5, 0.5, 2000); assert(r.click && r.x === 0.5, 'clicks after 2 s');
assert(!d(0.5, 0.5, 5000).click, 'no repeat click while still holding');
d(0.8, 0.5, 5100);                                   // move away -> re-armed
assert(!d(0.8, 0.5, 6000).click && d(0.8, 0.5, 7100).click, 'clicks again at new spot');
d(0.2, 0.2, 8000); d(0.4, 0.2, 9000);                // big move resets timer
assert(!d(0.4, 0.2, 10500).click && d(0.4, 0.2, 11000).click, 'timer restarts after moving');
d(0.3, 0.3, 12000); d(null); assert(!d(0.3, 0.3, 13500).click, 'losing the hand resets');
// Auto-zoom: TV occupies x 100..200, y 50..110 of a 320x180 frame; noise + a lamp that is bright in both frames.
const W = 320, Hh = 180, A = new Uint8ClampedArray(W * Hh * 4), B = new Uint8ClampedArray(W * Hh * 4);
let seed = 1; const rnd = () => (seed = seed * 16807 % 2147483647) / 2147483647;
for (let y = 0; y < Hh; y++) for (let x = 0; x < W; x++) {
  const i = (y * W + x) * 4, base = 60 + rnd() * 30, tv = x >= 100 && x < 200 && y >= 50 && y < 110, lamp = x > 280 && y < 20;
  for (let k = 0; k < 3; k++) { A[i + k] = lamp ? 250 : tv ? 15 : base; B[i + k] = lamp ? 250 : tv ? 230 : base + rnd() * 10; }
}
const z = brightBox(A, B, W, Hh, 0);
const near1 = (a, b) => assert(Math.abs(a - b) < 0.01, `${a} vs ${b}`);
near1(z.x, 100 / W); near1(z.w, 100 / W); near1(z.y, 50 / Hh); near1(z.h, 60 / Hh);
const zm = brightBox(A, B, W, Hh, 0.25); assert(zm.x < z.x && zm.x + zm.w > z.x + z.w, 'margin widens box');
assert.strictEqual(brightBox(A, A, W, Hh, 0.25), null, 'no flash -> no zoom');
const rep = makeDwell(800, 0.035, 9 / 16, true);
rep(0.95, 0.3, 0);
assert(rep(0.95, 0.3, 800).click && !rep(0.95, 0.3, 1200).click && rep(0.95, 0.3, 1600).click, 'control bar repeats while held');
// Hand shapes. Build a simple 2D hand: wrist at (0,0), fingers pointing up (negative y).
function hand({ fingersOut, thumbAtIndex }) {
  const L = Array.from({ length: 21 }, () => ({ x: 0, y: 0 }));
  const set = (i, x, y) => { L[i] = { x, y }; };
  set(0, 0, 0); set(9, 0, -100);                                  // wrist, middle knuckle (hand size 100)
  [[5, 6, 8, -30], [9, 10, 12, 0], [13, 14, 16, 30], [17, 18, 20, 55]].forEach(([k, pip, tip, x], i) => {
    set(k, x, -100); set(pip, x, -140);
    set(tip, x, fingersOut[i] ? -190 : -110);                     // curled tip folds back toward the palm
  });
  set(5, -30, -100);
  if (thumbAtIndex) set(4, L[8].x + 5, L[8].y + 5); else set(4, -110, -60);
  return L;
}
const open = handPose(hand({ fingersOut: [1, 1, 1, 1] }));
assert(open.open && open.pinch > 0.45, 'open palm detected');
const point = handPose(hand({ fingersOut: [1, 0, 0, 0] }));
assert(!point.open && point.pinch > 0.45, 'pointing is not open palm or pinch');
const pin = handPose(hand({ fingersOut: [1, 0, 0, 0], thumbAtIndex: true }));
assert(!pin.open && pin.pinch < 0.3, 'pinch detected');

const GO = { pinchIn: 0.3, pinchOut: 0.45, lookback: 150, dragStep: 0.08, swipe: 0.25, swipeMs: 450, cooldown: 700, aspect: 9 / 16 };
const F = (t, x, y, pinch = 1, openHand = false) => ({ t, tip: x == null ? null : [x, y], palm: x == null ? null : [x, y], open: openHand, pinch });
let g = makeGestures(GO);
assert.deepStrictEqual(g(F(0, 0.4, 0.5)).cursor, [0.4, 0.5], 'point moves cursor');
g(F(100, 0.4, 0.5)); g(F(200, 0.41, 0.52));                       // thumb coming in nudges the finger a bit
let o = g(F(240, 0.42, 0.53, 0.2));
assert(o.pinched && o.cursor[0] === 0.4, 'pinch aims where you pointed just before');
assert(g(F(300, 0.42, 0.53, 0.4)).pinched, 'hysteresis keeps pinch until clearly open');
o = g(F(340, 0.42, 0.53, 0.6)); assert(o.click && o.click[0] === 0.4, 'release clicks');

g = makeGestures(GO); g(F(0, 0.5, 0.5)); g(F(50, 0.5, 0.5, 0.2));
o = g(F(100, 0.6, 0.5, 0.2)); assert.strictEqual(o.key, 'right', 'pinch-drag right = arrow right');
o = g(F(150, 0.6, 0.7, 0.2)); assert.strictEqual(o.key, 'down', 'pinch-drag down = arrow down');
assert(!g(F(200, 0.6, 0.7, 0.8)).click, 'no click after dragging');

const swipe = (pts) => { const gg = makeGestures(GO); let k; pts.forEach(([t, x, y]) => { const r = gg(F(t, x, y, 1, true)); if (r.key) k = k || r.key; }); return k; };
assert.strictEqual(swipe([[0, .8, .5], [100, .65, .5], [200, .5, .5], [300, .4, .5]]), 'back', 'open hand right-to-left = back');
assert.strictEqual(swipe([[0, .2, .5], [100, .35, .5], [200, .5, .52]]), 'home', 'open hand left-to-right = home');
assert.strictEqual(swipe([[0, .5, .8], [100, .5, .6], [200, .5, .45]]), 'volup', 'open hand up = volume up');
assert.strictEqual(swipe([[0, .5, .5], [400, .52, .52], [800, .55, .5]]), undefined, 'slow drift is not a swipe');
g = makeGestures(GO); [[0, .8], [100, .6], [200, .4], [300, .2], [400, .05]].forEach(([t, x]) => g(F(t, x, .5, 1, true)));
assert(!g(F(500, .8, .5, 1, true)).key, 'one swipe fires once (cooldown)');
const Hi = homography(TARGETS, cam);   // TV -> camera, as used by the straightening shader
TARGETS.forEach(([u, v], i) => { const [x, y] = applyH(Hi, u, v); near(x, cam[i][0]); near(y, cam[i][1]); });
near(fromFlat(toFlat(0.3)), 0.3); near(toFlat(0), 0.25 / 1.5); near(fromFlat(1), 1.25);
// Marker centre: a small white square seen at an angle, plus a reflection elsewhere and darker exposure overall
{
  const W = 640, Hh = 360, A = new Uint8ClampedArray(W * Hh * 4), B = new Uint8ClampedArray(W * Hh * 4);
  const quad = [[0.30, 0.15], [0.80, 0.30], [0.78, 0.75], [0.32, 0.88]];
  const toTV = homography(quad, [[0, 0], [1, 0], [1, 1], [0, 1]]), toCam = homography([[0, 0], [1, 0], [1, 1], [0, 1]], quad);
  const target = [0.9, 0.9], want = applyH(toCam, ...target);
  for (let y = 0; y < Hh; y++) for (let x = 0; x < W; x++) {
    const i = (y * W + x) * 4, [u, v] = applyH(toTV, (x + .5) / W, (y + .5) / Hh);
    const marker = Math.abs(u - 0.9) < 0.05 * 9 / 16 * 1.0 + 0.028 && Math.abs(v - 0.9) < 0.05 && u <= 1 && v <= 1;
    const glare = Math.hypot(x - 100, y - 300) < 6;          // small reflection, weaker than the marker
    for (let k = 0; k < 3; k++) { A[i + k] = 90; B[i + k] = marker ? 240 : glare ? 160 : 80; }   // exposure dims the rest a bit
  }
  const c = blobCenter(A, B, W, Hh);
  assert(Math.abs(c[0] - want[0]) < 0.01 && Math.abs(c[1] - want[1]) < 0.01, `marker at ${c} vs ${want}`);
  assert.strictEqual(blobCenter(A, A, W, Hh), null, 'no marker -> null');
  const Bright = A.map(v => Math.min(255, v + 60));   // whole picture brightened by exposure, no marker
  assert.strictEqual(blobCenter(A, Bright, W, Hh), null, 'exposure change alone is not a marker');
  const both = B.map((v, i) => Math.min(255, v + 30));  // marker + exposure shift
  const c2 = blobCenter(A, both, W, Hh); assert(c2 && Math.abs(c2[0] - want[0]) < 0.01, 'marker found despite exposure shift');
}
// Least-squares fit over a 4x4 grid with small noise and one bad point (reflection)
{
  const quad = [[0.30, 0.15], [0.80, 0.30], [0.78, 0.75], [0.32, 0.88]];
  const toCam = homography([[0, 0], [1, 0], [1, 1], [0, 1]], quad);
  const G = [0.1, 0.366, 0.633, 0.9], tv = [], cam = [];
  let k = 0;
  G.forEach(v => G.forEach(u => { const [x, y] = applyH(toCam, u, v); const n = ((k++ * 37) % 7 - 3) * 0.0006; tv.push([u, v]); cam.push([x + n, y - n]); }));
  cam[5] = [cam[5][0] + 0.08, cam[5][1]];                                   // one wrong detection
  const fit = fitHomography(cam, tv);
  assert(!fit.used.includes(5), 'bad point rejected');
  assert(fit.err < 0.004, 'accurate fit: ' + fit.err);
  const [cu, cv] = applyH(fit.H, ...applyH(toCam, 0.5, 0.5)); assert(Math.abs(cu - 0.5) < 0.005 && Math.abs(cv - 0.5) < 0.005, 'centre maps right');
}
console.log('core tests passed');
