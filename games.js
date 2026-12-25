// Game registry — the lobby reads this list and renders the cards.
//
// Injecting a new game:
//   1. Drop a self-contained <file>.html next to index.html
//   2. Add an entry below: { id, title, file, icon }
//      icon (optional): SVG inner markup on a 0 0 32 32 viewBox, currentColor
//   3. Done. The lobby picks it up with no other wiring, and the file
//      still opens standalone (double-click / Quick Look).
//
// Rules for every game file: single file, zero external requests,
// sound synthesized with Web Audio. See README.md.

const GAMES = [
  {
    id: 'snake',
    title: 'Snake',
    file: 'snake.html',
    icon: '<path d="M6 21h7v5h6v-5h7" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"/><circle cx="6" cy="21" r="3.4" fill="currentColor"/>'
  },
  {
    id: 'tic-tac-toe',
    title: 'Tic-tac-toe',
    file: 'tic-tac-toe.html',
    icon: '<path d="M6 6l8 8M14 6l-8 8" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round"/><circle cx="22" cy="22" r="6" fill="none" stroke="currentColor" stroke-width="3"/>'
  },
  {
    id: 'merge-2048',
    title: '2048',
    file: 'merge-2048.html',
    icon: '<rect x="4" y="4" width="11" height="11" rx="2.5" fill="none" stroke="currentColor" stroke-width="2.5"/><rect x="17" y="17" width="11" height="11" rx="2.5" fill="currentColor"/>'
  }
];
