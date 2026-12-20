# Html-games-

A collection of self-contained HTML games. Each game is a single file with
zero external requests — it works fully offline.

## Tic-tac-toe (`index.html`)

- **Modes**: Vs computer (perfect minimax — unbeatable, best you can do is draw)
  or Two players (pass-and-play)
- **Scoring**: Endless tally · First to 5 · Single rounds
- **Feel**: SVG marks draw in, win line sweeps through the three cells, board
  shake + confetti on wins, score pop on tally changes, first move alternates
  each round (random first round), AI "thinks" for 300–600ms
- **Audio**: fully synthesized Web Audio — X/O blips panned to each cell's 3D
  position (HRTF), win arpeggio across the winning cells, quiet generative
  ambient loop that ducks at round end. Mute with the 🔊 button or `M`
  (persisted in `localStorage`)
- **Input**: tap, arrow keys + Enter/Space, keys 1–9 place directly,
  Esc returns to menu
- Respects `prefers-reduced-motion` (cuts shake/confetti)

### Tests

Headless harness (Node, no dependencies) — all 8 win lines, draw detection,
all three scoring formats, mode helpers, and a property test where the perfect
AI plays 2,000 random games and never loses:

```sh
node --test tests/tictactoe.test.js
```
