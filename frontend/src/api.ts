import type { Difficulty, GameMode, GameSession, HintResponse, LeaderboardEntry, MoveResponse, SoleilRoomState } from './types';
import { createOfflineSession, applyOfflineMove, getOfflineSmartHint, solveOfflineBoard } from './offlineEngine';

const API_BASE = import.meta.env.VITE_API_URL ?? '/api';

async function requestJson<T>(path: string, init?: RequestInit): Promise<T> {
  const res = await fetch(`${API_BASE}${path}`, {
    ...init,
    headers: {
      'Content-Type': 'application/json',
      ...(init?.headers ?? {}),
    },
  });
  const data = await res.json();
  if (!res.ok) {
    throw new Error(data.error ?? `Erreur HTTP ${res.status}`);
  }
  return data as T;
}

export async function checkBackendHealth(): Promise<{ online: boolean; javaVersion?: string; dailyDate?: string }> {
  try {
    const data = await requestJson<{ status: string; javaVersion: string; dailyDate: string }>('/health');
    return { online: data.status === 'UP', javaVersion: data.javaVersion, dailyDate: data.dailyDate };
  } catch {
    return { online: false };
  }
}

export async function startNewGame(mode: GameMode, difficulty: Difficulty): Promise<{ session: GameSession; offline: boolean }> {
  try {
    const session = await requestJson<GameSession>('/games', {
      method: 'POST',
      body: JSON.stringify({ mode, difficulty }),
    });
    return { session, offline: false };
  } catch {
    return { session: createOfflineSession(mode, difficulty), offline: true };
  }
}

export async function submitMove(
  session: GameSession,
  offline: boolean,
  row: number,
  col: number,
  value: number,
  guardianWatching: boolean,
  elapsedSeconds: number
): Promise<MoveResponse> {
  if (!offline) {
    try {
      return await requestJson<MoveResponse>(`/games/${session.id}/move`, {
        method: 'POST',
        body: JSON.stringify({ row, col, value, guardianWatching, elapsedSeconds }),
      });
    } catch {
      // Fallback seamlessly if backend stopped mid-session
    }
  }
  return applyOfflineMove(session, row, col, value, guardianWatching, elapsedSeconds);
}

export async function requestSmartHint(session: GameSession, offline: boolean): Promise<HintResponse> {
  if (!offline) {
    try {
      return await requestJson<HintResponse>(`/games/${session.id}/hint`, {
        method: 'POST',
        body: JSON.stringify({}),
      });
    } catch {
      // Fallback
    }
  }
  return getOfflineSmartHint(session.currentGrid, session.solutionGrid);
}

export async function solveCustomBoard(board: number[][]): Promise<{
  solvable: boolean;
  unique?: boolean;
  solutionCount: number;
  solution?: number[][];
  conflicts?: { row: number; col: number; reason: string }[];
}> {
  try {
    return await requestJson('/sudoku/solve', {
      method: 'POST',
      body: JSON.stringify({ board }),
    });
  } catch {
    return solveOfflineBoard(board);
  }
}

export async function hintCustomBoard(board: number[][]): Promise<HintResponse> {
  try {
    return await requestJson<HintResponse>('/sudoku/hint', {
      method: 'POST',
      body: JSON.stringify({ board }),
    });
  } catch {
    return getOfflineSmartHint(board);
  }
}

const LOCAL_LB_KEY = 'soleil-local-leaderboard';

export async function fetchLeaderboard(mode = 'ALL'): Promise<LeaderboardEntry[]> {
  try {
    const res = await requestJson<{ entries: LeaderboardEntry[] }>(`/leaderboard?mode=${encodeURIComponent(mode)}`);
    return res.entries;
  } catch {
    const raw = localStorage.getItem(LOCAL_LB_KEY);
    const list: LeaderboardEntry[] = raw ? JSON.parse(raw) : [];
    return mode === 'ALL' ? list : list.filter((e) => e.mode === mode);
  }
}

export async function saveLeaderboardScore(payload: {
  playerName: string;
  mode: string;
  difficulty: string;
  score: number;
  elapsedSeconds: number;
  mistakes: number;
  soleilStrikes: number;
}): Promise<LeaderboardEntry> {
  try {
    return await requestJson<LeaderboardEntry>('/leaderboard', {
      method: 'POST',
      body: JSON.stringify(payload),
    });
  } catch {
    const entry: LeaderboardEntry = {
      id: Math.random().toString(36).slice(2, 10),
      ...payload,
      completedAt: new Date().toISOString(),
    };
    const raw = localStorage.getItem(LOCAL_LB_KEY);
    const list: LeaderboardEntry[] = raw ? JSON.parse(raw) : [];
    list.push(entry);
    list.sort((a, b) => b.score - a.score);
    localStorage.setItem(LOCAL_LB_KEY, JSON.stringify(list.slice(0, 30)));
    return entry;
  }
}

export async function createOrJoinArenaRoom(params: {
  code?: string;
  difficulty: Difficulty;
  playerName: string;
}): Promise<SoleilRoomState> {
  return requestJson<SoleilRoomState>('/rooms', {
    method: 'POST',
    body: JSON.stringify(params),
  });
}

export async function sendArenaMove(
  code: string,
  payload: { playerName: string; row: number; col: number; value: number }
): Promise<{
  accepted: boolean;
  correct?: boolean;
  caughtBySoleil?: boolean;
  frozen?: boolean;
  reason?: string;
  room: SoleilRoomState;
}> {
  return requestJson(`/rooms/${encodeURIComponent(code)}/move`, {
    method: 'POST',
    body: JSON.stringify(payload),
  });
}

export function subscribeToArenaEvents(
  code: string,
  onUpdate: (state: SoleilRoomState, eventName: string) => void,
  onError?: () => void
): () => void {
  const es = new EventSource(`${API_BASE}/rooms/${encodeURIComponent(code)}/events`);
  const handle = (eventName: string) => (ev: MessageEvent) => {
    try {
      const parsed = JSON.parse(ev.data) as SoleilRoomState;
      onUpdate(parsed, eventName);
    } catch {
      // Ignore malformed frame
    }
  };
  es.addEventListener('room_state', handle('room_state'));
  es.addEventListener('guardian_phase', handle('guardian_phase'));
  es.addEventListener('player_caught', handle('player_caught'));
  es.onerror = () => {
    onError?.();
  };
  return () => es.close();
}
