'use strict';
/* Headless harness: loads the inline script from index.html into a VM
   (no DOM, so the UI IIFE returns early) and tests the pure game logic. */

const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const html = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8');
const scriptMatch = html.match(/<script>([\s\S]*?)<\/script>/);
assert.ok(scriptMatch, 'inline script found in index.html');

const sandbox = { console, module: { exports: {} }, exports: {} };
vm.createContext(sandbox);
vm.runInContext(scriptMatch[1], sandbox);
const TTT = sandbox.__TTT__ || sandbox.module.exports;
assert.ok(TTT, 'game logic API exported');

const {
  LINES, getWinner, bestMove, shouldAiMove, otherMark, nextFirstMark,
  createMatch, applyRoundResult
} = TTT;

test('all 8 win lines are detected for X and O', () => {
  assert.equal(LINES.length, 8);
  for (const line of LINES) {
    for (const mark of ['X', 'O']) {
      const board = Array(9).fill(null);
      line.forEach(i => { board[i] = mark; });
      const r = getWinner(board);
      assert.equal(r.winner, mark, `line ${line} for ${mark}`);
      assert.deepEqual(r.line, line);
    }
  }
});

test('draw detection on a full board with no winner', () => {
  const board = ['X', 'O', 'X', 'X', 'O', 'O', 'O', 'X', 'X'];
  const r = getWinner(board);
  assert.equal(r.winner, 'draw');
  assert.equal(r.line, null);
});

test('no winner on empty or partial boards', () => {
  assert.equal(getWinner(Array(9).fill(null)), null);
  assert.equal(getWinner(['X', 'O', 'X', null, null, null, null, null, null]), null);
});

test('AI takes the win and blocks the threat', () => {
  const block = ['X', 'X', null, 'O', null, null, null, null, null];
  assert.equal(bestMove(block, 'O'), 2, 'O must block X at cell 2');
  const win = ['O', 'O', null, 'X', 'X', null, null, null, null];
  assert.equal(bestMove(win, 'O'), 2, 'O must take the winning cell 2');
  const partial = ['X', null, 'O', null, 'X', null, null, null, 'O'];
  const idx = bestMove(partial, 'O');
  assert.equal(partial[idx], null, 'bestMove returns an empty cell');
});

function randomMove(board) {
  const empty = board.map((c, i) => (c === null ? i : -1)).filter(i => i >= 0);
  return empty[Math.floor(Math.random() * empty.length)];
}

function playGame(aiMark, firstMark) {
  const board = Array(9).fill(null);
  let turn = firstMark;
  while (true) {
    const r = getWinner(board);
    if (r) return r.winner;
    const idx = turn === aiMark ? bestMove(board, aiMark) : randomMove(board);
    board[idx] = turn;
    turn = otherMark(turn);
  }
}

test('perfect AI never loses: 1000 random games as O (second) + 1000 as X (first)', () => {
  for (let g = 0; g < 1000; g++) {
    assert.notEqual(playGame('O', 'X'), 'X', `AI (O) lost game ${g}`);
    assert.notEqual(playGame('X', 'X'), 'O', `AI (X) lost game ${g}`);
  }
});

test('AI vs AI always draws', () => {
  const board = Array(9).fill(null);
  let turn = 'X';
  while (!getWinner(board)) {
    board[bestMove(board, turn)] = turn;
    turn = otherMark(turn);
  }
  assert.equal(getWinner(board).winner, 'draw');
});

test('scoring: endless tally accumulates and never ends', () => {
  const m = createMatch('endless');
  assert.equal(applyRoundResult(m, 'X'), 'continue');
  assert.equal(m.x, 1);
  for (let i = 0; i < 10; i++) assert.equal(applyRoundResult(m, 'X'), 'continue');
  assert.equal(m.x, 11);
  assert.equal(m.round, 11);
});

test('scoring: first to 5 ends exactly at 5, draws do not end it', () => {
  const m = createMatch('firstTo5');
  for (let i = 0; i < 4; i++) assert.equal(applyRoundResult(m, 'X'), 'continue');
  assert.equal(applyRoundResult(m, 'X'), 'matchEnd');
  assert.equal(m.x, 5);
  const m2 = createMatch('firstTo5');
  for (let i = 0; i < 20; i++) assert.equal(applyRoundResult(m2, 'draw'), 'continue');
  assert.equal(m2.draws, 20);
});

test('scoring: single rounds never end, tally still tracked', () => {
  const m = createMatch('single');
  assert.equal(applyRoundResult(m, 'O'), 'continue');
  assert.equal(m.o, 1);
  assert.equal(m.round, 1);
});

test('mode helpers: first mark alternates, AI moves only in cpu mode on its turn', () => {
  assert.equal(nextFirstMark('X'), 'O');
  assert.equal(nextFirstMark('O'), 'X');
  assert.equal(otherMark('X'), 'O');
  assert.equal(shouldAiMove('cpu', 'O', 'O'), true);
  assert.equal(shouldAiMove('cpu', 'X', 'O'), false);
  assert.equal(shouldAiMove('two', 'O', 'O'), false);
});

test('required UI strings are present', () => {
  for (const s of ['Tic-tac-toe', 'Vs computer', 'Two players', 'Endless', 'First to 5',
                   'Single', 'Draw', 'Again', 'Menu', 'wins!']) {
    assert.ok(html.includes(s), `missing string: ${s}`);
  }
});

test('offline: no external URLs, scripts, styles, or network calls', () => {
  assert.ok(!/https?:\/\//.test(html), 'no http(s) URLs');
  assert.ok(!/<script[^>]+src=/.test(html), 'no external scripts');
  assert.ok(!/<link[^>]+href=/.test(html), 'no external stylesheets');
  assert.ok(!/@import/.test(html), 'no CSS imports');
  assert.ok(!/url\(/.test(html), 'no CSS url() references');
  assert.ok(!/\bfetch\s*\(/.test(html), 'no fetch calls');
  assert.ok(!/XMLHttpRequest/.test(html), 'no XHR');
});
