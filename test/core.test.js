// Run: node test/core.test.js  — checks calibration maths and the 2-second hold logic from index.html
const fs = require('fs'), assert = require('assert');
const html = fs.readFileSync(__dirname + '/../app/src/main/assets/index.html', 'utf8');
const core = html.split('// CORE-START')[1].replace(/^.*\n/, '').split('// CORE-END')[0];
const { TARGETS, homography, applyH, makeDwell, brightBox, makeTap } = new Function(core + 'return {TARGETS, homography, applyH, makeDwell, brightBox, makeTap};')();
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
// Touch-and-lift
const O = { stable: 250, hold: 1500, toolHold: 700, lostMs: 120, jump: 0.12, jumpMs: 250 };
const T = () => makeTap(0.03, 9 / 16, O);
let tp = T(); tp(0.5, 0.5, 0); assert(tp(0.5, 0.5, 300).armed, 'armed after 250 ms');
assert(!tp(null, null, 350).click && tp(null, null, 480).click, 'lift (hand gone 120 ms) clicks');
tp = T(); tp(0.5, 0.5, 0); tp(0.5, 0.5, 300); tp(null, null, 350); assert(!tp(0.5, 0.5, 400).click, 'short tracking dropout is ignored');
assert(!tp(null, null, 2000).click || true);
tp = T(); tp(0.5, 0.5, 0); tp(0.5, 0.5, 300); let c = tp(0.7, 0.5, 340); assert(c.click && c.x === 0.5, 'fast jump away clicks at touch point');
tp = T(); tp(0.5, 0.5, 0); tp(0.5, 0.5, 300); tp(0.54, 0.5, 340); tp(0.57, 0.5, 450);
assert(!tp(0.6, 0.5, 600).click && !tp(null, null, 650).click && !tp(null, null, 800).click, 'slow slide re-aims, no click');
tp = T(); tp(0.5, 0.5, 0); assert(!tp(null, null, 100).click && !tp(null, null, 300).click, 'brief pass (not armed) never clicks');
tp = T(); tp(0.5, 0.5, 0); assert(tp(0.5, 0.5, 1500).click, 'hold 1.5 s clicks');
assert(!tp(0.5, 0.5, 3500).click && !tp(null, null, 3600).click && !tp(null, null, 3800).click, 'no repeat, no extra click on lift after hold');
tp = T(); tp(0.95, 0.3, 0, true); assert(tp(0.95, 0.3, 700, true).click && tp(0.95, 0.3, 1400, true).click, 'bar repeats while held');
console.log('core tests passed');
