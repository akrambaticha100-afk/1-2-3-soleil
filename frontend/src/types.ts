export type Difficulty = 'FACILE' | 'MOYEN' | 'DIFFICILE' | 'SOLAIRE';
export type GameMode = 'SOLEIL' | 'CLASSIQUE' | 'QUOTIDIEN';
export type AppTab = 'JOUER' | 'ARENE' | 'SOLVEUR' | 'CLASSEMENT';
export type GuardianPhase = 'COUNTING' | 'WARNING' | 'WATCHING';

export interface ConflictCell {
  row: number;
  col: number;
  reason: string;
}

export interface GameSession {
  id: string;
  mode: GameMode;
  difficulty: Difficulty;
  difficultyLabel: string;
  initialGrid: number[][];
  currentGrid: number[][];
  solutionGrid?: number[][];
  movesCount: number;
  mistakes: number;
  hintsUsed: number;
  soleilStrikes: number;
  score: number;
  completed: boolean;
  elapsedSeconds: number;
  createdAt: string;
}

export interface MoveResponse {
  caughtBySoleil: boolean;
  burnedCell?: [number, number] | null;
  valid?: boolean;
  correct?: boolean;
  victory?: boolean;
  message?: string;
  conflicts?: ConflictCell[];
  session: GameSession;
}

export interface HintResponse {
  row: number;
  col: number;
  value: number;
  technique: string;
  explanation: string;
  score?: number;
  hintsUsed?: number;
}

export interface LeaderboardEntry {
  id: string;
  playerName: string;
  mode: string;
  difficulty: string;
  score: number;
  elapsedSeconds: number;
  mistakes: number;
  soleilStrikes: number;
  completedAt: string;
}

export interface RoomPlayer {
  playerName: string;
  score: number;
  cellsSolved: number;
  strikes: number;
  frozenRemainingMs: number;
  cursorRow: number;
  cursorCol: number;
}

export interface SoleilRoomState {
  code: string;
  difficulty: Difficulty;
  initialGrid: number[][];
  sharedGrid: number[][];
  guardianPhase: GuardianPhase;
  chantText: string;
  phaseRemainingMs: number;
  completed: boolean;
  players: RoomPlayer[];
}
