// Run: node test/core.test.js  — checks the calibration maths and gesture logic from index.html
const fs = require('fs'), assert = require('assert');
const html = fs.readFileSync(__dirname + '/../app/src/main/assets/index.html', 'utf8');
const core = html.split('// CORE-START')[1].replace(/^.*\n/, '').split('// CORE-END')[0];
const { TARGETS, UNIT, fromFlat, toFlat, homography, applyH, handPose, makeGestures } = new Function(core + 'return {TARGETS, UNIT, fromFlat, toFlat, homography, applyH, handPose, makeGestures};')();
const near = (a, b) => assert(Math.abs(a - b) < 1e-6, `${a} != ${b}`);

// A tilted, perspective-skewed view of the TV, like a camera off to one side.
const cam = [[0.30, 0.20], [0.75, 0.28], [0.70, 0.70], [0.32, 0.80]];
const H = homography(cam, TARGETS);
cam.forEach(([x, y], i) => { const [u, v] = applyH(H, x, y); near(u, TARGETS[i][0]); near(v, TARGETS[i][1]); });
const [cu, cv] = applyH(H, ...applyH(homography(TARGETS, cam), 0.5, 0.5)); near(cu, 0.5); near(cv, 0.5);
assert.strictEqual(homography([[0, 0], [1, 1], [2, 2], [3, 3]], TARGETS), null, 'collinear points rejected');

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
// Corner calibration: dragged screen corners -> stored reference points -> TV coordinates
{
  const corners = [[0.30, 0.15], [0.80, 0.30], [0.78, 0.75], [0.32, 0.88]];
  const toCam = homography(UNIT, corners), pts = TARGETS.map(([u, v]) => applyH(toCam, u, v)), Hc = homography(pts, TARGETS);
  corners.forEach(([x, y], i) => { const [u, v] = applyH(Hc, x, y); near(u, UNIT[i][0]); near(v, UNIT[i][1]); });
  const back = UNIT.map(([u, v]) => applyH(homography(TARGETS, pts), u, v));   // reopening the editor shows the same corners
  back.forEach(([x, y], i) => { near(x, corners[i][0]); near(y, corners[i][1]); });
}
console.log('core tests passed');
