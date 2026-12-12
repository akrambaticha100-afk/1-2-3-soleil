import type { ConflictCell, Difficulty, GameMode, GameSession, HintResponse, MoveResponse } from './types';

const CLUES: Record<Difficulty, { clues: number; label: string; baseScore: number }> = {
  FACILE: { clues: 44, label: 'Facile', baseScore: 100 },
  MOYEN: { clues: 34, label: 'Moyen', baseScore: 250 },
  DIFFICILE: { clues: 27, label: 'Difficile', baseScore: 500 },
  SOLAIRE: { clues: 23, label: 'Solaire', baseScore: 1000 },
};

function copyGrid(g: number[][]): number[][] {
  return g.map((r) => [...r]);
}

function seededRandom(seed: number): () => number {
  let s = seed >>> 0;
  return () => {
    s = (s * 1664525 + 1013904223) >>> 0;
    return s / 0x100000000;
  };
}

export function findBoardConflicts(board: number[][]): ConflictCell[] {
  const conflicts: ConflictCell[] = [];
  for (let r = 0; r < 9; r++) {
    for (let c = 0; c < 9; c++) {
      const v = board[r][c];
      if (!v) continue;
      let reason: string | null = null;
      for (let i = 0; i < 9; i++) {
        if (i !== c && board[r][i] === v) reason = `Doublon du ${v} en ligne ${r + 1}`;
        if (i !== r && board[i][c] === v) reason = `Doublon du ${v} en colonne ${c + 1}`;
      }
      const br = Math.floor(r / 3) * 3;
      const bc = Math.floor(c / 3) * 3;
      for (let rr = br; rr < br + 3; rr++) {
        for (let cc = bc; cc < bc + 3; cc++) {
          if ((rr !== r || cc !== c) && board[rr][cc] === v) {
            reason = `Doublon du ${v} dans le cadran 3×3`;
          }
        }
      }
      if (reason) conflicts.push({ row: r, col: c, reason });
    }
  }
  return conflicts;
}

function availableDigits(grid: number[][], row: number, col: number): number[] {
  const used = new Set<number>();
  for (let i = 0; i < 9; i++) {
    if (grid[row][i]) used.add(grid[row][i]);
    if (grid[i][col]) used.add(grid[i][col]);
  }
  const br = Math.floor(row / 3) * 3;
  const bc = Math.floor(col / 3) * 3;
  for (let r = br; r < br + 3; r++) {
    for (let c = bc; c < bc + 3; c++) {
      if (grid[r][c]) used.add(grid[r][c]);
    }
  }
  const res: number[] = [];
  for (let d = 1; d <= 9; d++) {
    if (!used.has(d)) res.push(d);
  }
  return res;
}

function countSolutions(grid: number[][], limit: number): number {
  let bestR = -1;
  let bestC = -1;
  let bestCands: number[] | null = null;

  for (let r = 0; r < 9; r++) {
    for (let c = 0; c < 9; c++) {
      if (grid[r][c] === 0) {
        const cands = availableDigits(grid, r, c);
        if (cands.length === 0) return 0;
        if (!bestCands || cands.length < bestCands.length) {
          bestCands = cands;
          bestR = r;
          bestC = c;
        }
      }
    }
  }
  if (bestR === -1) return 1;

  let count = 0;
  for (const val of bestCands!) {
    grid[bestR][bestC] = val;
    count += countSolutions(grid, limit - count);
    grid[bestR][bestC] = 0;
    if (count >= limit) return count;
  }
  return count;
}

function fillFullGrid(grid: number[][], rng: () => number): boolean {
  let bestR = -1;
  let bestC = -1;
  let bestCands: number[] | null = null;

  for (let r = 0; r < 9; r++) {
    for (let c = 0; c < 9; c++) {
      if (grid[r][c] === 0) {
        const cands = availableDigits(grid, r, c);
        if (cands.length === 0) return false;
        if (!bestCands || cands.length < bestCands.length) {
          bestCands = cands;
          bestR = r;
          bestC = c;
        }
      }
    }
  }
  if (bestR === -1) return true;

  const shuffled = [...bestCands!];
  for (let i = shuffled.length - 1; i > 0; i--) {
    const j = Math.floor(rng() * (i + 1));
    [shuffled[i], shuffled[j]] = [shuffled[j], shuffled[i]];
  }

  for (const v of shuffled) {
    grid[bestR][bestC] = v;
    if (fillFullGrid(grid, rng)) return true;
    grid[bestR][bestC] = 0;
  }
  return false;
}

export function createOfflineSession(mode: GameMode, difficulty: Difficulty): GameSession {
  const meta = CLUES[difficulty];
  const today = new Date().toISOString().slice(0, 10);
  const seed =
    mode === 'QUOTIDIEN'
      ? Array.from(today + difficulty).reduce((acc, ch) => (acc * 31 + ch.charCodeAt(0)) >>> 0, 2026)
      : Math.floor(Math.random() * 0xffffffff);

  const rng = seededRandom(seed);
  const full = Array.from({ length: 9 }, () => Array(9).fill(0));
  fillFullGrid(full, rng);

  const solution = copyGrid(full);
  const puzzle = copyGrid(full);

  const coords: [number, number][] = [];
  for (let r = 0; r < 9; r++) for (let c = 0; c < 9; c++) coords.push([r, c]);
  for (let i = coords.length - 1; i > 0; i--) {
    const j = Math.floor(rng() * (i + 1));
    [coords[i], coords[j]] = [coords[j], coords[i]];
  }

  let cluesLeft = 81;
  for (const [r, c] of coords) {
    if (cluesLeft <= meta.clues) break;
    const backup = puzzle[r][c];
    puzzle[r][c] = 0;
    if (countSolutions(puzzle, 2) !== 1) {
      puzzle[r][c] = backup;
    } else {
      cluesLeft--;
    }
  }

  return {
    id: `local-${Math.random().toString(36).slice(2, 10)}`,
    mode,
    difficulty,
    difficultyLabel: meta.label,
    initialGrid: copyGrid(puzzle),
    currentGrid: copyGrid(puzzle),
    solutionGrid: solution,
    movesCount: 0,
    mistakes: 0,
    hintsUsed: 0,
    soleilStrikes: 0,
    score: meta.baseScore,
    completed: false,
    elapsedSeconds: 0,
    createdAt: new Date().toISOString(),
  };
}

export function applyOfflineMove(
  prev: GameSession,
  row: number,
  col: number,
  value: number,
  guardianWatching: boolean,
  elapsedSeconds: number
): MoveResponse {
  const next: GameSession = {
    ...prev,
    currentGrid: copyGrid(prev.currentGrid),
    elapsedSeconds: Math.max(prev.elapsedSeconds, elapsedSeconds),
  };

  if (next.mode === 'SOLEIL' && guardianWatching) {
    next.soleilStrikes += 1;
    next.score = Math.max(0, next.score - 120);
    const filled: [number, number][] = [];
    for (let r = 0; r < 9; r++) {
      for (let c = 0; c < 9; c++) {
        if (next.initialGrid[r][c] === 0 && next.currentGrid[r][c] !== 0) {
          filled.push([r, c]);
        }
      }
    }
    let burnedCell: [number, number] | null = null;
    if (filled.length > 0) {
      burnedCell = filled[Math.floor(Math.random() * filled.length)];
      next.currentGrid[burnedCell[0]][burnedCell[1]] = 0;
    }
    return {
      caughtBySoleil: true,
      burnedCell,
      message: 'SOLEIL ! Le Gardien vous a surpris en mouvement !',
      session: next,
    };
  }

  next.movesCount += 1;
  if (value === 0) {
    next.currentGrid[row][col] = 0;
    return { caughtBySoleil: false, valid: true, correct: true, session: next };
  }

  const expected = next.solutionGrid?.[row]?.[col];
  const isCorrect = expected ? expected === value : availableDigits(next.currentGrid, row, col).includes(value);
  next.currentGrid[row][col] = value;

  if (!isCorrect) {
    next.mistakes += 1;
    next.score = Math.max(0, next.score - 45);
    return {
      caughtBySoleil: false,
      valid: false,
      correct: false,
      message: "Ce chiffre s'écarte de la solution solaire.",
      conflicts: findBoardConflicts(next.currentGrid),
      session: next,
    };
  }

  next.score += next.mode === 'SOLEIL' ? 35 : 20;
  const isDone = next.currentGrid.every((r, ri) =>
    r.every((cell, ci) => cell !== 0 && (!next.solutionGrid || cell === next.solutionGrid[ri][ci]))
  );
  if (isDone) {
    next.completed = true;
    next.score += Math.max(0, Math.floor((600 - next.elapsedSeconds) / 2));
  }

  return {
    caughtBySoleil: false,
    valid: true,
    correct: true,
    victory: isDone,
    conflicts: findBoardConflicts(next.currentGrid),
    session: next,
  };
}

export function solveOfflineBoard(board: number[][]) {
  const conflicts = findBoardConflicts(board);
  if (conflicts.length > 0) {
    return { solvable: false, solutionCount: 0, conflicts };
  }
  const copy = copyGrid(board);
  const count = countSolutions(copy, 2);
  const solved = copyGrid(board);
  const ok = fillFullGrid(solved, () => 0);
  return {
    solvable: ok,
    unique: count === 1,
    solutionCount: count,
    solution: ok ? solved : undefined,
  };
}

export function getOfflineSmartHint(board: number[][], solution?: number[][]): HintResponse {
  for (let r = 0; r < 9; r++) {
    for (let c = 0; c < 9; c++) {
      if (board[r][c] === 0) {
        const cands = availableDigits(board, r, c);
        if (cands.length === 1) {
          return {
            row: r,
            col: c,
            value: cands[0],
            technique: 'Singleton Nu',
            explanation: `À la case L${r + 1}·C${c + 1}, seul le chiffre ${cands[0]} est compatible avec la ligne, la colonne et le cadran.`,
          };
        }
      }
    }
  }
  const solved = solution ?? solveOfflineBoard(board).solution;
  if (!solved) {
    throw new Error('Grille impossible à résoudre.');
  }
  for (let r = 0; r < 9; r++) {
    for (let c = 0; c < 9; c++) {
      if (board[r][c] === 0) {
        return {
          row: r,
          col: c,
          value: solved[r][c],
          technique: 'Rayon Solaire',
          explanation: `La déduction logique révèle le chiffre ${solved[r][c]} à la case L${r + 1}·C${c + 1}.`,
        };
      }
    }
  }
  throw new Error('Grille déjà complète.');
}
