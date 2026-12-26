// Game registry — the lobby reads this list and renders the cards.
//
// Injecting a new game:
//   1. Drop a self-contained <file>.html next to index.html
//   2. Add an entry below: { id, title, file, icon }
//      icon (optional): SVG inner markup on a 0 0 32 32 viewBox, currentColor
//      logo (optional): image path (e.g. vendor/x.jpg) shown instead of icon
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
  },
  {
    id: 'flap-flight',
    title: 'Flap Flight',
    file: 'flap-flight.html',
    icon: '<path d="M5 17c5-8 13-11 22-9-4 4-6 7-7 11-4-3-9-3-15-2z" fill="currentColor"/><path d="M12 21q3 3 8 3" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>'
  },
  {
    id: 'minesweeper',
    title: 'Minesweeper',
    file: 'minesweeper.html',
    icon: '<circle cx="16" cy="16" r="7" fill="currentColor"/><path d="M16 3v5M16 24v5M3 16h5M24 16h5M7 7l3.6 3.6M21.4 21.4L25 25M25 7l-3.6 3.6M10.6 21.4L7 25" stroke="currentColor" stroke-width="2.5" stroke-linecap="round"/>'
  },
  {
    id: 'brick-breaker',
    title: 'Brick Breaker',
    file: 'brick-breaker.html',
    icon: '<rect x="4" y="8" width="11" height="7" rx="1.5" fill="currentColor"/><rect x="17" y="8" width="11" height="7" rx="1.5" fill="currentColor" opacity=".55"/><rect x="4" y="17" width="11" height="7" rx="1.5" fill="currentColor" opacity=".55"/><rect x="17" y="17" width="11" height="7" rx="1.5" fill="currentColor"/>'
  },
  {
    id: 'memory-flip',
    title: 'Memory Flip',
    file: 'memory-flip.html',
    icon: '<rect x="4" y="9" width="11" height="15" rx="2.5" fill="none" stroke="currentColor" stroke-width="2.5"/><rect x="17" y="8" width="11" height="16" rx="2.5" fill="currentColor"/>'
  },
  {
    id: 'tetris',
    title: 'Tetris',
    file: 'tetris.html',
    icon: '<rect x="5" y="5" width="8" height="8" rx="1.5" fill="currentColor"/><rect x="5" y="15" width="8" height="8" rx="1.5" fill="currentColor"/><rect x="15" y="15" width="8" height="8" rx="1.5" fill="currentColor"/><rect x="25" y="15" width="8" height="8" rx="1.5" fill="currentColor" opacity=".55"/>'
  },
  {
    id: 'pull-pin',
    title: 'Pull the Pin',
    file: 'pull-pin.html',
    logo: 'vendor/pullpin-logo.jpg',
    icon: '<path d="M10 3c2.5 3 4 5 4 7a4 4 0 1 1-8 0c0-2 1.5-4 4-7z" fill="currentColor" opacity=".55"/><path d="M4 20h16" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round"/><circle cx="24" cy="20" r="4" fill="currentColor"/>'
  }
];
