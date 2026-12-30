#!/usr/bin/env node
/**
 * Headless test for TapeLens' measuring logic.
 *
 * There is no WebGL/camera in CI, so this loads the real app module with a stubbed
 * DOM and a stubbed renderer, and exercises the parts that decide what a measurement
 * *is*: hit picking, the ΔY maths, the scene geometry, labels, units, undo and saving.
 * three.js itself runs for real, so the vector/quaternion work is genuine.
 *
 *   node tools/test-measure.mjs
 */

import { readFileSync, writeFileSync, mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, resolve, dirname } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const HERE = dirname(fileURLToPath(import.meta.url));
const APP = resolve(HERE, '..', 'measure-camera');
const THREE_PATH = join(APP, 'vendor', 'three.module.min.js');

// node tools/test-measure.mjs [path/to/app.html]   (default: the source app)
const TARGET = process.argv[2] ? resolve(process.argv[2]) : join(APP, 'index.html');

/* ------------------------------- stubs ------------------------------- */

const ctx2d = new Proxy({}, {
  get: (t, k) => (k in t ? t[k] : () => {}),
  set: (t, k, v) => { t[k] = v; return true; },
});

function mkEl(tag = 'div') {
  return {
    tagName: tag, style: {}, dataset: {}, children: [], hidden: false, disabled: false,
    textContent: '', innerHTML: '', width: 0, height: 0,
    classList: {
      _s: new Set(),
      add(...a) { a.forEach((x) => this._s.add(x)); },
      remove(...a) { a.forEach((x) => this._s.delete(x)); },
      toggle(c, on) {
        const v = on === undefined ? !this._s.has(c) : on;
        if (v) this._s.add(c); else this._s.delete(c);
        return v;
      },
      contains(c) { return this._s.has(c); },
    },
    addEventListener() {}, removeEventListener() {},
    appendChild(c) { this.children.push(c); return c; },
    append(...c) { this.children.push(...c); },
    setAttribute() {}, getAttribute() { return null; },
    querySelector() { return mkEl(); }, querySelectorAll() { return []; },
    getContext(kind) { return kind === '2d' ? ctx2d : null; },
  };
}

const selCache = new Map();
globalThis.document = {
  body: mkEl('body'),
  createElement: (t) => mkEl(t),
  querySelector(sel) {
    if (!selCache.has(sel)) selCache.set(sel, mkEl());
    return selCache.get(sel);
  },
  querySelectorAll: () => [],
  addEventListener() {},
};

const store = new Map();
globalThis.localStorage = {
  getItem: (k) => (store.has(k) ? store.get(k) : null),
  setItem: (k, v) => store.set(k, String(v)),
  removeItem: (k) => store.delete(k),
};
globalThis.location = { protocol: 'http:', hostname: 'localhost', href: 'http://localhost/' };
Object.defineProperty(globalThis, 'navigator', {
  value: { vibrate() {}, userAgent: 'node' },
  configurable: true, writable: true,
});
globalThis.window = Object.assign(globalThis, {
  innerWidth: 412, innerHeight: 915, devicePixelRatio: 2,
  addEventListener() {}, self: globalThis, top: globalThis,
});
globalThis.requestAnimationFrame = (fn) => setTimeout(() => fn(0), 0);

/* --------------------- build a testable app copy --------------------- */

globalThis.__TAPELENS_TEST__ = true;
const html = readFileSync(TARGET, 'utf8');
const inline = html.match(/<script type="module">([\s\S]*?)<\/script>/);
if (!inline) throw new Error('could not find the module script in index.html');

let js = inline[1]
  .replace("'./vendor/three.module.min.js'", `'${pathToFileURL(THREE_PATH).href}'`)
  // WebGL isn't available headless: swap the renderer for a recording stub.
  .replace(
    /const renderer = new THREE\.WebGLRenderer\([^;]*?\);/,
    `const renderer = {
      setPixelRatio(){}, setSize(){}, setClearColor(){}, setClearAlpha(){}, render(){},
      domElement: globalThis.document.createElement('canvas'),
      setAnimationLoop(fn){ globalThis.__loop = fn; },
      xr: {
        enabled: false, isPresenting: false,
        setReferenceSpaceType(){}, setSession: async () => {},
        getCamera(){ return camera; },
        getReferenceSpace(){ return globalThis.__refSpace || null; },
      },
    };`,
  );

const dir = mkdtempSync(join(tmpdir(), 'tapelens-'));
const testable = join(dir, 'app.mjs');
writeFileSync(testable, js);

await import(pathToFileURL(testable).href);
const T = globalThis.__T;
if (!T) throw new Error('the app did not expose its test seam (__TAPELENS_TEST__)');
const THREE = await import(pathToFileURL(THREE_PATH).href);
const S = T.state;

/* ------------------------------ assertions ------------------------------ */

let pass = 0;
let fail = 0;
const ok = (name, cond, extra = '') => {
  if (cond) { pass += 1; console.log(`  \u2713 ${name}`); }
  else { fail += 1; console.log(`  \u2717 ${name}  ${extra}`); }
};
const near = (a, b, tol = 0.05) => Math.abs(a - b) <= tol;
const group = (title) => console.log(`\n\u2014 ${title} \u2014`);

group('formatting');
ok('metric height 172 → "172.0 cm"', T.fmtHeight(172) === '172.0 cm', T.fmtHeight(172));
S.units = 'imperial';
ok('imperial height 172 → 5′ 7.7″', T.fmtHeight(172) === '5′ 7.7″', T.fmtHeight(172));
S.units = 'metric';
ok('distance 250 cm → "2.50 m"', T.fmtDistance(250) === '2.50 m', T.fmtDistance(250));
ok('distance 42 cm → "42.0 cm"', T.fmtDistance(42) === '42.0 cm', T.fmtDistance(42));
S.units = 'imperial';
ok('imperial distance 250 cm → 8′ 2.4″', T.fmtDistance(250) === '8′ 2.4″', T.fmtDistance(250));
S.units = 'metric';

group('hit picking (floor vs wall)');
const mkHit = (axis, angle, pos) => {
  const q = new THREE.Quaternion().setFromAxisAngle(axis, angle);
  return {
    getPose: () => ({
      transform: {
        orientation: { x: q.x, y: q.y, z: q.z, w: q.w },
        position: { x: pos[0], y: pos[1], z: pos[2] },
      },
    }),
    createAnchor: () => ({ anchorSpace: {} }),
  };
};
const wall = mkHit(new THREE.Vector3(1, 0, 0), Math.PI / 2, [1, 1, -2]);
const floor = mkHit(new THREE.Vector3(1, 0, 0), 0, [0, -1.5, -2]);
S.mode = 'height';
S.points = [];
ok('picks the horizontal plane when the floor is wanted', T.pickHit([wall, floor], {})?.horizontal === true);
ok('flags a wall-only hit as not horizontal', T.pickHit([wall], {})?.horizontal === false);
S.points = [{ pos: new THREE.Vector3(0, 0, -2) }];
ok('after the floor is set the first hit wins (head may be off-plane)', T.pickHit([wall, floor], {})?.pos.y === 1);

group('measuring maths');
T.clearPoints();
S.mode = 'height';
S.points = [
  { anchor: null, pos: new THREE.Vector3(-0.4, 0.02, -2.6), horizontal: true },
  { anchor: null, pos: new THREE.Vector3(0.45, 1.74, -2.45), horizontal: false },
];
T.buildVisuals();
T.camera.position.set(0, 1.6, 0);
T.camera.updateMatrixWorld(true);
T.updateScene();
ok('height = ΔY of the two points (≈172.0 cm)', near(S.smooth.verticalCm, 172, 0.5), S.smooth.verticalCm);
ok('direct distance is the 3D diagonal', near(S.smooth.directCm, Math.hypot(0.85, 1.72, 0.15) * 100, 0.5), S.smooth.directCm);
ok('bold segment length = Δheight', near(S.visuals.bold.scale.y, 1.72, 0.01), S.visuals.bold.scale.y);
ok('vertical line sits at the horizontal midpoint', near(S.visuals.bold.position.x, 0.025, 0.01) && near(S.visuals.bold.position.y, 0.88, 0.01));
ok('label reads "≈ 172.0 cm"', S.visuals.label.userData.text === '≈ 172.0 cm', S.visuals.label.userData.text);
ok('label keeps a 4:1 sprite aspect', near(S.visuals.label.scale.x / S.visuals.label.scale.y, 4, 0.001));
ok('floor ring sits at the base', near(S.visuals.ring.position.y, 0.02, 0.001));
ok('result card shows the height', T.el.resultValue.textContent === '≈ 172.0 cm', T.el.resultValue.textContent);
ok('result card is visible', T.el.result.classList.contains('show'));

group('units toggle');
S.units = 'imperial';
T.updateScene();
ok('label switches to feet/inches', S.visuals.label.userData.text === '≈ 5′ 7.7″', S.visuals.label.userData.text);
S.units = 'metric';
T.updateScene();

group('distance mode');
T.modeSet('distance');
ok('switching mode clears the points', S.points.length === 0);
S.points = [
  { anchor: null, pos: new THREE.Vector3(0, 0, -1) },
  { anchor: null, pos: new THREE.Vector3(0, 0, -2.5) },
];
T.buildVisuals();
T.updateScene();
ok('150 cm straight ahead', near(S.smooth.directCm, 150, 0.5), S.smooth.directCm);
ok('distance label', S.visuals.label.userData.text === '≈ 1.50 m', S.visuals.label.userData.text);

group('placing points');
T.clearPoints();
S.mode = 'height';
S.hit = null;
T.placePoint();
ok('no hit → no point placed', S.points.length === 0);
S.hit = { result: wall, horizontal: false, pos: new THREE.Vector3(1, 0.5, -2) };
T.placePoint();
ok('a wall can never be the floor point', S.points.length === 0);
S.hit = { result: floor, horizontal: true, pos: new THREE.Vector3(0, -1.4, -2) };
T.placePoint();
ok('floor hit accepted', S.points.length === 1);
ok('marker added to the scene', S.markers.length === 1 && T.world.children.length >= 1);
S.hit = { result: wall, horizontal: false, pos: new THREE.Vector3(0, 0.32, -2) };
T.placePoint();
ok('head point accepted off-plane', S.points.length === 2);
ok('visuals built once both points exist', !!S.visuals);
ok('＋ disabled at two points', T.el.addBtn.disabled === true);
T.undoPoint();
ok('undo drops the head point', S.points.length === 1 && S.visuals === null);

group('saving');
T.clearPoints();
S.mode = 'height';
S.points = [
  { anchor: null, pos: new THREE.Vector3(0, 0, -2) },
  { anchor: null, pos: new THREE.Vector3(0, 1.65, -2) },
];
T.buildVisuals();
T.updateScene();
T.saveMeasurement();
ok('written to localStorage', (globalThis.localStorage.getItem('tapelens.history.v1') || '').includes('165'));
ok('one history item', S.saved.length === 1, JSON.stringify(S.saved));
ok('saved text is formatted', S.saved[0].text === '165.0 cm', S.saved[0].text);
ok('saving clears the working points', S.points.length === 0);

group('session teardown');
S.points = [
  { anchor: null, pos: new THREE.Vector3(0, 0, -2) },
  { anchor: null, pos: new THREE.Vector3(0, 1.6, -2) },
];
T.addMarker();
T.buildVisuals();
T.onSessionEnd();
ok('points, visuals and markers all cleared', S.points.length === 0 && S.visuals === null && S.markers.length === 0);
ok('scene group empty again', T.world.children.length === 0, T.world.children.length);

console.log(`\n${pass} passed, ${fail} failed  \u2014  target: ${TARGET}\n`);
process.exit(fail ? 1 : 0);
