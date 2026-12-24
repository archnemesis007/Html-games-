#!/usr/bin/env node
// find-game.js — brief any AI on making the next game for this arcade,
// then validate the JSON idea list it gives back.
//
//   node tools/find-game.js                    print the paste-ready brief
//   node tools/find-game.js --check ideas.json validate the AI's answer
//   node tools/find-game.js --check -           read the answer from stdin
//
// Zero dependencies, offline-safe. Inventory comes from games.js, the
// standards come from README.md — both stay the single source of truth.

'use strict';

const fs = require('fs');
const path = require('path');

const ROOT = path.join(__dirname, '..');
const ID_RE = /^[a-z][a-z0-9]*(-[a-z0-9]+)*$/;
const BANNED = /https?:\/\/|fonts\.googleapis|fonts\.gstatic|cdn\.|unpkg|jsdelivr|cdnjs|<link[^>]+href=["']https?/i;

// ---------- live inventory ----------

function loadGames() {
  const src = fs.readFileSync(path.join(ROOT, 'games.js'), 'utf8');
  const m = src.match(/const\s+GAMES\s*=\s*(\[[\s\S]*?\n\]);?/);
  if (!m) throw new Error('could not find GAMES array in games.js');
  return new Function('return ' + m[1])(); // repo file, trusted
}

function diskGames() {
  return fs.readdirSync(ROOT)
    .filter(f => f.endsWith('.html') && f !== 'index.html')
    .sort();
}

function readmeSections() {
  const md = fs.readFileSync(path.join(ROOT, 'README.md'), 'utf8');
  const want = ['## Workflow', '## Injecting a game',
                '### Feel', '### Audio', '### Text', '### Packaging'];
  const out = [];
  const lines = md.split('\n');
  for (let i = 0; i < lines.length; i++) {
    const h = lines[i].trim();
    if (want.includes(h)) {
      const parts = [h];
      for (let j = i + 1; j < lines.length; j++) {
        if (/^#{2,3}\s/.test(lines[j])) break;
        parts.push(lines[j]);
      }
      out.push(parts.join('\n').trim());
    }
  }
  return out.join('\n\n');
}

// ---------- mode 1: the brief ----------

function printBrief() {
  const games = loadGames();
  const disk = diskGames();
  const registered = games.map(g => g.file);
  const orphans = disk.filter(f => !registered.includes(f));
  const missing = registered.filter(f => !disk.includes(f));

  const inv = games.map(g => {
    const kb = (fs.statSync(path.join(ROOT, g.file)).size / 1024).toFixed(1);
    return `- **${g.title}** (\`${g.id}\` → ${g.file}, ${kb} KB)`;
  }).join('\n');

  const drift = [];
  if (orphans.length) drift.push(`- WARN files on disk not in registry: ${orphans.join(', ')}`);
  if (missing.length) drift.push(`- WARN registry entries with no file: ${missing.join(', ')}`);
  if (!drift.length) drift.push('- registry and disk are in sync');

  console.log(`# New-game brief — Html-games arcade
Paste EVERYTHING below this line to an AI. Save its JSON answer as
ideas.json, then run:  node tools/find-game.js --check ideas.json

---

## App
One arcade app, many short games. \`index.html\` is an iframe lobby; every
game is a single self-contained \`.html\` file beside it, registered with one
entry in \`games.js\` ({ id, title, file, icon }). No build step, no bundler,
no network — games must work with Airplane Mode on.

## Existing games — do NOT duplicate these
${inv}
${drift.join('\n')}

Genre whitespace: the arcade currently covers arcade (Snake) and board
(Tic-tac-toe). Strongly prefer OTHER genres: puzzle, reaction, memory,
word, card, rhythm, sports-arcade, idle/incremental, tower-defense-lite,
roguelite-lite — anything that fits short mobile sessions.

## Standards (verbatim from README — every game must obey all of it)
${readmeSections()}

## Injection steps after a game is chosen
1. Build \`<id>.html\` under the standards above.
2. Add one entry to \`games.js\`: { id, title, file, icon }.
3. Test twice: inside the lobby, and standalone.
4. Commit.

## What YOU (the AI) must return
A JSON array of 3–5 game ideas. Pure JSON — no markdown fences, no prose
around it. Each element:

{
  "id": "lowercase-kebab-slug",
  "title": "Display Title",
  "genre": "puzzle | reaction | memory | ...",
  "pitch": "1-2 sentences a human would read first",
  "loop": "the core 30-second gameplay loop, one sentence",
  "controls": "touch controls (joystick/tap/swipe/buttons) + keyboard",
  "screens": ["title", "play", "pause", "gameover"],
  "sfx": ["event names that each get a synthesized Web Audio sound"],
  "storage": "the localStorage key for best score / settings",
  "fits": "why it suits portrait phone, short sessions, fully offline"
}

Hard rules for your answer:
- \`id\` must be unique, lowercase-kebab, and must not equal any existing id.
- No URLs, CDNs, web fonts, image or audio files anywhere in the answer.
- Every idea must be buildable as ONE file by one person in one sitting.
- Prefer ideas where feedback (particles, sound, screen shake) is easy —
  the app's feel standard demands every event reacts.
`);
}

// ---------- mode 2: check the AI's answer ----------

function parseAnswer(text) {
  // tolerate markdown fences and surrounding prose
  const fenced = text.match(/```(?:json)?\s*([\s\S]*?)```/);
  const candidate = fenced ? fenced[1] : text;
  try { return JSON.parse(candidate.trim()); } catch (_) {}
  const arr = candidate.match(/\[[\s\S]*\]/);
  if (arr) { try { return JSON.parse(arr[0]); } catch (_) {} }
  const obj = candidate.match(/\{[\s\S]*\}/);
  if (obj) { try { return JSON.parse(obj[0]); } catch (_) {} }
  throw new Error('no parseable JSON found (expected a JSON array of ideas)');
}

function collectStrings(v, out = []) {
  if (typeof v === 'string') out.push(v);
  else if (Array.isArray(v)) v.forEach(x => collectStrings(x, out));
  else if (v && typeof v === 'object') Object.values(v).forEach(x => collectStrings(x, out));
  return out;
}

function checkIdea(idea, idx, taken, disk) {
  const fails = [];
  const at = `idea[${idx}]`;

  if (!idea || typeof idea !== 'object') return [`${at}: not an object`];

  for (const f of ['id', 'title', 'genre', 'pitch', 'loop', 'controls', 'screens', 'sfx', 'storage', 'fits']) {
    if (idea[f] === undefined || idea[f] === null || idea[f] === '') fails.push(`${at}: missing "${f}"`);
  }
  if (fails.length) return fails;

  if (typeof idea.id !== 'string' || !ID_RE.test(idea.id))
    fails.push(`${at}: id "${idea.id}" must be lowercase-kebab (a-z, 0-9, hyphens)`);
  else if (taken.has(idea.id))
    fails.push(`${at}: id "${idea.id}" collides with an existing game`);
  else if (disk.includes(`${idea.id}.html`))
    fails.push(`${at}: id "${idea.id}" already has a file on disk (${idea.id}.html)`);

  if (!Array.isArray(idea.screens) || !idea.screens.includes('play'))
    fails.push(`${at}: screens must be an array including "play" (full state flow required)`);
  if (!Array.isArray(idea.sfx) || idea.sfx.length < 3)
    fails.push(`${at}: sfx needs >= 3 event sounds (feel standard: nothing is silent)`);

  const controls = String(idea.controls).toLowerCase();
  if (!/touch|tap|swipe|joystick|thumb/.test(controls))
    fails.push(`${at}: controls must describe touch input (phone-first)`);
  if (!/key|button|tap|swipe|joystick/.test(controls))
    fails.push(`${at}: controls must describe a concrete input method`);

  for (const s of collectStrings(idea)) {
    if (BANNED.test(s)) fails.push(`${at}: external reference in "${s.slice(0, 70)}" — offline rule`);
  }
  return fails;
}

function runCheck(file) {
  const text = file === '-' ? fs.readFileSync(0, 'utf8') : fs.readFileSync(file, 'utf8');
  const ideas = parseAnswer(text);
  const list = Array.isArray(ideas) ? ideas : (ideas && ideas.ideas) || null;
  if (!Array.isArray(list)) throw new Error('JSON must be an array of ideas (or { "ideas": [...] })');

  const taken = new Set(loadGames().map(g => g.id));
  const disk = diskGames();

  const results = list.map((idea, i) => ({ idea, fails: checkIdea(idea, i, taken, disk) }));
  let passed = 0;
  for (const { idea, fails } of results) {
    const label = (idea && idea.id) || '?';
    if (fails.length) {
      console.log(`FAIL  ${label}`);
      for (const f of fails) console.log(`      ${f}`);
    } else {
      passed++;
      console.log(`PASS  ${label}  — ${idea.title} (${idea.genre})`);
    }
  }
  const failed = results.length - passed;
  console.log(`\n${results.length} idea(s): ${passed} passed, ${failed} failed.`);
  if (failed) {
    console.log('Fix the FAILED ideas (or drop them) before building.');
    process.exit(1);
  }
  console.log('All good — pick one and build <id>.html, then add it to games.js.');
}

// ---------- cli ----------

const args = process.argv.slice(2);
if (args[0] === '--check') {
  if (!args[1]) { console.error('usage: node tools/find-game.js --check <ideas.json | ->'); process.exit(2); }
  try { runCheck(args[1]); }
  catch (e) { console.error('error: ' + e.message); process.exit(2); }
} else if (args[0] === '--help' || args[0] === '-h') {
  console.log('usage: node tools/find-game.js [--check <ideas.json | ->]');
} else if (args.length === 0) {
  printBrief();
} else {
  console.error(`unknown option: ${args[0]} (try --help)`);
  process.exit(2);
}
