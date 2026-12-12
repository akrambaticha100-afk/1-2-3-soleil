import React, { useCallback, useEffect, useRef, useState } from 'react';
import {
  checkBackendHealth,
  requestSmartHint,
  saveLeaderboardScore,
  startNewGame,
  submitMove,
} from './api';
import { ArenaView } from './components/ArenaView';
import { LeaderboardView } from './components/LeaderboardView';
import { SolverStudioView } from './components/SolverStudioView';
import { SudokuBoard } from './components/SudokuBoard';
import { SunGuardianDial } from './components/SunGuardianDial';
import { soleilAudio } from './sound';
import type {
  AppTab,
  ConflictCell,
  Difficulty,
  GameMode,
  GameSession,
  GuardianPhase,
  HintResponse,
} from './types';

interface HistoryEntry {
  row: number;
  col: number;
  prevVal: number;
  nextVal: number;
}

type SchemePref = 'system' | 'light' | 'dark';

function readInitialScheme(): SchemePref {
  try {
    const v = localStorage.getItem('soleil-color-scheme');
    if (v === 'light' || v === 'dark') return v;
  } catch {}
  return 'system';
}

export const App: React.FC = () => {
  const [activeTab, setActiveTab] = useState<AppTab>('JOUER');
  const [backendInfo, setBackendInfo] = useState<{ online: boolean; javaVersion?: string; dailyDate?: string }>({
    online: false,
  });

  // Game configuration & state
  const [mode, setMode] = useState<GameMode>('SOLEIL');
  const [difficulty, setDifficulty] = useState<Difficulty>('MOYEN');
  const [session, setSession] = useState<GameSession | null>(null);
  const [isOfflineSession, setIsOfflineSession] = useState(false);
  const [selectedCell, setSelectedCell] = useState<[number, number]>([4, 4]);
  const [notesMode, setNotesMode] = useState(false);
  const [notes, setNotes] = useState<Record<string, number[]>>({});
  const [conflicts, setConflicts] = useState<ConflictCell[]>([]);
  const [activeHint, setActiveHint] = useState<HintResponse | null>(null);
  const [burnedCell, setBurnedCell] = useState<[number, number] | null>(null);
  const [feedback, setFeedback] = useState<{ text: string; kind: 'info' | 'error' | 'success' } | null>(null);
  const [undoStack, setUndoStack] = useState<HistoryEntry[]>([]);
  const [redoStack, setRedoStack] = useState<HistoryEntry[]>([]);
  const [elapsedSeconds, setElapsedSeconds] = useState(0);
  const [paused, setPaused] = useState(false);

  // "1, 2, 3, Soleil !" Solo Guardian State Machine
  const [guardianPhase, setGuardianPhase] = useState<GuardianPhase>('COUNTING');
  const [chantText, setChantText] = useState('1… 2…');
  const [phaseProgress, setPhaseProgress] = useState(0);

  // Settings & Modals (Native <dialog> refs per Modern Web Guidance)
  const rulesDialogRef = useRef<HTMLDialogElement>(null);
  const settingsDialogRef = useRef<HTMLDialogElement>(null);
  const victoryDialogRef = useRef<HTMLDialogElement>(null);

  const [soundEnabled, setSoundEnabled] = useState(true);
  const [schemePref, setSchemePref] = useState<SchemePref>(readInitialScheme);
  const [systemIsDark, setSystemIsDark] = useState(
    () => typeof window !== 'undefined' && window.matchMedia('(prefers-color-scheme: dark)').matches
  );

  // Victory score saving
  const [winnerName, setWinnerName] = useState(() => localStorage.getItem('soleil-player-name') || 'Akram');
  const [scoreSaved, setScoreSaved] = useState(false);

  // Apply color-scheme preference to <meta name="color-scheme">
  useEffect(() => {
    const meta = document.querySelector('meta[name="color-scheme"]');
    if (meta) {
      meta.setAttribute('content', schemePref === 'system' ? 'light dark' : schemePref);
    }
    try {
      if (schemePref === 'system') {
        localStorage.removeItem('soleil-color-scheme');
      } else {
        localStorage.setItem('soleil-color-scheme', schemePref);
      }
    } catch {}
  }, [schemePref]);

  useEffect(() => {
    const mq = window.matchMedia('(prefers-color-scheme: dark)');
    const handler = (e: MediaQueryListEvent) => setSystemIsDark(e.matches);
    mq.addEventListener('change', handler);
    return () => mq.removeEventListener('change', handler);
  }, []);

  useEffect(() => {
    const onStorage = (e: StorageEvent) => {
      if (e.key === 'soleil-color-scheme') {
        setSchemePref(readInitialScheme());
      }
    };
    window.addEventListener('storage', onStorage);
    return () => window.removeEventListener('storage', onStorage);
  }, []);

  useEffect(() => {
    soleilAudio.enabled = soundEnabled;
  }, [soundEnabled]);

  // Dynamic page title per SPA view (Modern Web Guidance: accessibility 2.4.2)
  useEffect(() => {
    const titles: Record<AppTab, string> = {
      JOUER: 'Jouer — 1, 2, 3, Soleil ! Atelier Sudoku',
      ARENE: 'Arène Temps Réel — 1, 2, 3, Soleil !',
      SOLVEUR: 'Atelier Solveur & Analyse — 1, 2, 3, Soleil !',
      CLASSEMENT: 'Palmarès Solaire — 1, 2, 3, Soleil !',
    };
    document.title = titles[activeTab];
  }, [activeTab]);

  // Poll backend health
  useEffect(() => {
    checkBackendHealth().then(setBackendInfo);
    const id = setInterval(() => {
      checkBackendHealth().then(setBackendInfo);
    }, 12000);
    return () => clearInterval(id);
  }, []);

  const launchGame = useCallback(async (targetMode: GameMode, targetDiff: Difficulty) => {
    setFeedback(null);
    setActiveHint(null);
    setBurnedCell(null);
    setConflicts([]);
    setNotes({});
    setUndoStack([]);
    setRedoStack([]);
    setElapsedSeconds(0);
    setPaused(false);
    setScoreSaved(false);
    setGuardianPhase('COUNTING');
    setChantText('1… 2…');

    const { session: created, offline } = await startNewGame(targetMode, targetDiff);
    setSession(created);
    setIsOfflineSession(offline);

    // Focus first empty cell
    outer: for (let r = 0; r < 9; r++) {
      for (let c = 0; c < 9; c++) {
        if (created.initialGrid[r][c] === 0) {
          setSelectedCell([r, c]);
          break outer;
        }
      }
    }
  }, []);

  useEffect(() => {
    launchGame('SOLEIL', 'MOYEN');
  }, [launchGame]);

  // Elapsed game timer
  useEffect(() => {
    if (!session || session.completed || paused || activeTab !== 'JOUER') return;
    const timer = setInterval(() => {
      setElapsedSeconds((s) => s + 1);
    }, 1000);
    return () => clearInterval(timer);
  }, [session, paused, activeTab]);

  // "1, 2, 3, Soleil !" Solo Guardian Loop
  useEffect(() => {
    if (!session || session.mode !== 'SOLEIL' || session.completed || paused || activeTab !== 'JOUER') {
      return;
    }

    let phase: GuardianPhase = 'COUNTING';
    let phaseStart = performance.now();
    let phaseDuration = 4800 + Math.random() * 2000;
    let beat2Played = false;

    setGuardianPhase('COUNTING');
    setChantText('1…');
    soleilAudio.playCountBeat(1);

    const interval = setInterval(() => {
      const now = performance.now();
      const elapsed = now - phaseStart;
      const ratio = Math.min(1, elapsed / phaseDuration);
      setPhaseProgress(ratio);

      if (phase === 'COUNTING' && ratio > 0.5 && !beat2Played) {
        beat2Played = true;
        setChantText('1… 2…');
        soleilAudio.playCountBeat(2);
      }

      if (elapsed >= phaseDuration) {
        phaseStart = now;
        if (phase === 'COUNTING') {
          phase = 'WARNING';
          phaseDuration = 1250 + Math.random() * 550;
          setGuardianPhase('WARNING');
          setChantText('1… 2… 3…');
          soleilAudio.playCountBeat(3);
        } else if (phase === 'WARNING') {
          phase = 'WATCHING';
          phaseDuration = 2300 + Math.random() * 1100;
          setGuardianPhase('WATCHING');
          setChantText('SOLEIL !');
          soleilAudio.playSoleilTurn();
        } else {
          phase = 'COUNTING';
          beat2Played = false;
          phaseDuration = 4500 + Math.random() * 2200;
          setGuardianPhase('COUNTING');
          setChantText('1…');
          soleilAudio.playCountBeat(1);
        }
        setPhaseProgress(0);
      }
    }, 80);

    return () => clearInterval(interval);
  }, [session?.id, session?.mode, session?.completed, paused, activeTab]);

  const handleDigitInput = async (digit: number, targetRow?: number, targetCol?: number) => {
    if (!session || session.completed || paused) return;
    const r = targetRow ?? selectedCell[0];
    const c = targetCol ?? selectedCell[1];

    if (session.initialGrid[r][c] !== 0) {
      setFeedback({ text: 'Indice gravé dans la pierre : cette case ne peut pas être modifiée.', kind: 'info' });
      return;
    }

    // Pencil notes mode (note taking when Guardian is NOT watching)
    if (notesMode && digit !== 0 && !(session.mode === 'SOLEIL' && guardianPhase === 'WATCHING')) {
      if (session.currentGrid[r][c] !== 0) return;
      const key = `${r},${c}`;
      setNotes((prev) => {
        const cur = prev[key] ?? [];
        const updated = cur.includes(digit) ? cur.filter((n) => n !== digit) : [...cur, digit].sort();
        return { ...prev, [key]: updated };
      });
      soleilAudio.playTilePlace(digit);
      return;
    }

    const prevVal = session.currentGrid[r][c];
    const watching = session.mode === 'SOLEIL' && guardianPhase === 'WATCHING';

    const resp = await submitMove(session, isOfflineSession, r, c, digit, watching, elapsedSeconds);
    setSession(resp.session);
    setActiveHint(null);

    if (resp.caughtBySoleil) {
      soleilAudio.playPenaltyStrike();
      setBurnedCell(resp.burnedCell ?? [r, c]);
      setFeedback({
        text: resp.message ?? 'SOLEIL ! Le Gardien vous a surpris en mouvement (-120 pts) !',
        kind: 'error',
      });
      setTimeout(() => setBurnedCell(null), 1600);
      return;
    }

    setConflicts(resp.conflicts ?? []);
    if (prevVal !== digit) {
      setUndoStack((s) => [...s, { row: r, col: c, prevVal, nextVal: digit }]);
      setRedoStack([]);
    }

    // Clear pencil notes on filled cell
    if (digit !== 0) {
      setNotes((prev) => {
        const copy = { ...prev };
        delete copy[`${r},${c}`];
        return copy;
      });
    }

    if (resp.correct === false) {
      soleilAudio.playPenaltyStrike();
      setFeedback({
        text: resp.message ?? 'Ce chiffre crée une dissonance logique (-45 pts).',
        kind: 'error',
      });
    } else {
      soleilAudio.playTilePlace(digit || 2);
      setFeedback(null);
    }

    if (resp.victory || resp.session.completed) {
      soleilAudio.playVictoryChord();
      victoryDialogRef.current?.showModal();
    }
  };

  const handleUndo = async () => {
    if (!session || undoStack.length === 0) return;
    const last = undoStack[undoStack.length - 1];
    setUndoStack((s) => s.slice(0, -1));
    setRedoStack((s) => [...s, last]);
    setSelectedCell([last.row, last.col]);
    const resp = await submitMove(session, isOfflineSession, last.row, last.col, last.prevVal, false, elapsedSeconds);
    setSession(resp.session);
    setConflicts(resp.conflicts ?? []);
  };

  const handleRedo = async () => {
    if (!session || redoStack.length === 0) return;
    const entry = redoStack[redoStack.length - 1];
    setRedoStack((s) => s.slice(0, -1));
    setUndoStack((s) => [...s, entry]);
    setSelectedCell([entry.row, entry.col]);
    const resp = await submitMove(session, isOfflineSession, entry.row, entry.col, entry.nextVal, false, elapsedSeconds);
    setSession(resp.session);
    setConflicts(resp.conflicts ?? []);
  };

  const handleSmartHint = async () => {
    if (!session || session.completed) return;
    try {
      const h = await requestSmartHint(session, isOfflineSession);
      setActiveHint(h);
      setSelectedCell([h.row, h.col]);
      if (typeof h.score === 'number') {
        setSession((prev) => (prev ? { ...prev, score: h.score!, hintsUsed: h.hintsUsed ?? prev.hintsUsed + 1 } : prev));
      }
      setFeedback({
        text: `${h.technique} : ${h.explanation}`,
        kind: 'info',
      });
    } catch (err) {
      setFeedback({
        text: err instanceof Error ? err.message : 'Indice indisponible.',
        kind: 'error',
      });
    }
  };

  const handleSaveVictoryScore = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!session || scoreSaved) return;
    const clean = winnerName.trim() || 'Voyageur Solaire';
    localStorage.setItem('soleil-player-name', clean);
    await saveLeaderboardScore({
      playerName: clean,
      mode: session.mode,
      difficulty: session.difficulty,
      score: session.score,
      elapsedSeconds,
      mistakes: session.mistakes,
      soleilStrikes: session.soleilStrikes,
    });
    setScoreSaved(true);
  };

  const countRemainingDigits = (d: number): number => {
    if (!session) return 9;
    let count = 0;
    for (let r = 0; r < 9; r++) {
      for (let c = 0; c < 9; c++) {
        if (session.currentGrid[r][c] === d) count++;
      }
    }
    return Math.max(0, 9 - count);
  };

  const formatClock = (sec: number) => {
    const m = Math.floor(sec / 60);
    const s = sec % 60;
    return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`;
  };

  const filledCellsCount = session
    ? session.currentGrid.reduce((acc, row) => acc + row.filter((v) => v !== 0).length, 0)
    : 0;

  return (
    <>
      <a href="#main-title" className="skip-link visually-hidden">
        Aller au contenu principal
      </a>

      <header className="site-header">
        <div className="header-inner">
          <div className="brand-lockup">
            <svg className="brand-sun-icon" aria-hidden="true" viewBox="0 0 48 48" width="38" height="38">
              <circle cx="24" cy="24" r="21" fill="var(--cobalt)" />
              <circle cx="24" cy="24" r="10" fill="var(--ochre)" />
              <g stroke="var(--ochre)" strokeWidth="2.4" strokeLinecap="round">
                <line x1="24" y1="5" x2="24" y2="10" />
                <line x1="24" y1="38" x2="24" y2="43" />
                <line x1="5" y1="24" x2="10" y2="24" />
                <line x1="38" y1="24" x2="43" y2="24" />
              </g>
            </svg>
            <div>
              <span className="brand-title">1, 2, 3, Soleil !</span>
              <span className="brand-subtitle">Atelier Sudoku &amp; Cadran Solaire</span>
            </div>
          </div>

          <nav aria-label="Navigation principale" className="primary-nav">
            {(
              [
                { id: 'JOUER', label: 'Jouer' },
                { id: 'ARENE', label: 'Arène Direct' },
                { id: 'SOLVEUR', label: 'Solveur' },
                { id: 'CLASSEMENT', label: 'Palmarès' },
              ] as { id: AppTab; label: string }[]
            ).map((tab) => (
              <button
                key={tab.id}
                type="button"
                aria-current={activeTab === tab.id ? 'page' : undefined}
                className={`nav-tab ${activeTab === tab.id ? 'nav-tab-active' : ''}`}
                onClick={() => setActiveTab(tab.id)}
              >
                {tab.label}
              </button>
            ))}
          </nav>

          <div className="header-utilities">
            <span
              className={`api-badge ${backendInfo.online ? 'api-online' : 'api-offline'}`}
              aria-label={backendInfo.online ? `Serveur Java actif (${backendInfo.javaVersion})` : 'Mode autonome local'}
            >
              <span className="api-dot" aria-hidden="true" />
              {backendInfo.online ? `Java ${backendInfo.javaVersion?.split('.')[0] ?? '25'} API` : 'Moteur Local'}
            </span>

            <button
              type="button"
              className="btn-icon-text"
              onClick={() => rulesDialogRef.current?.showModal()}
            >
              Règles
            </button>

            <button
              type="button"
              className="btn-icon-text"
              onClick={() => settingsDialogRef.current?.showModal()}
            >
              Réglages
            </button>
          </div>
        </div>
      </header>

      <main className="main-container">
        <h1 id="main-title" tabIndex={-1} className="visually-hidden">
          1, 2, 3, Soleil ! — Atelier Sudoku Solaire
        </h1>

        {activeTab === 'JOUER' && session && (
          <div className="play-workspace">
            <div className="play-left-column">
              {/* Mode & Difficulty Toolbar */}
              <div className="mode-bar panel-surface">
                <div className="mode-selector" role="group" aria-label="Choix du mode de jeu">
                  {(
                    [
                      { id: 'SOLEIL', label: '1, 2, 3, Soleil !' },
                      { id: 'CLASSIQUE', label: 'Classique' },
                      { id: 'QUOTIDIEN', label: 'Quotidien' },
                    ] as { id: GameMode; label: string }[]
                  ).map((m) => (
                    <button
                      key={m.id}
                      type="button"
                      aria-pressed={mode === m.id}
                      className={`pill-btn ${mode === m.id ? 'pill-active' : ''}`}
                      onClick={() => {
                        setMode(m.id);
                        launchGame(m.id, difficulty);
                      }}
                    >
                      {m.label}
                    </button>
                  ))}
                </div>

                <div className="difficulty-selector">
                  <label htmlFor="diff-select" className="sr-label">
                    Difficulté :
                  </label>
                  <select
                    id="diff-select"
                    value={difficulty}
                    onChange={(e) => {
                      const nextDiff = e.target.value as Difficulty;
                      setDifficulty(nextDiff);
                      launchGame(mode, nextDiff);
                    }}
                  >
                    <option value="FACILE">Facile (44)</option>
                    <option value="MOYEN">Moyen (34)</option>
                    <option value="DIFFICILE">Difficile (27)</option>
                    <option value="SOLAIRE">Solaire (23)</option>
                  </select>

                  <button
                    type="button"
                    className="btn-secondary btn-compact"
                    onClick={() => launchGame(mode, difficulty)}
                  >
                    Nouvelle grille
                  </button>
                </div>
              </div>

              {/* Signature Sundial Guardian Banner */}
              <SunGuardianDial
                active={session.mode === 'SOLEIL'}
                phase={guardianPhase}
                chantText={chantText}
                progressRatio={phaseProgress}
                strikes={session.soleilStrikes}
              />

              {feedback && (
                <div
                  className={`inline-feedback feedback-${feedback.kind}`}
                  role={feedback.kind === 'error' ? 'alert' : 'status'}
                >
                  <span>{feedback.text}</span>
                  {activeHint && (
                    <button
                      type="button"
                      className="btn-apply-hint"
                      onClick={() => handleDigitInput(activeHint.value, activeHint.row, activeHint.col)}
                    >
                      Poser {activeHint.value}
                    </button>
                  )}
                </div>
              )}

              {/* 9x9 Ceramic Tile Board */}
              <div className="board-stage">
                {paused ? (
                  <div className="paused-veil panel-surface">
                    <h2>Cadran en pause à l’ombre</h2>
                    <p>Le chronomètre et le Gardien sont suspendus.</p>
                    <button type="button" className="btn-primary" onClick={() => setPaused(false)}>
                      Reprendre la partie
                    </button>
                  </div>
                ) : (
                  <SudokuBoard
                    initialGrid={session.initialGrid}
                    currentGrid={session.currentGrid}
                    notes={notes}
                    selectedCell={selectedCell}
                    onSelectCell={(r, c) => setSelectedCell([r, c])}
                    onInputDigit={(d) => handleDigitInput(d)}
                    conflicts={conflicts}
                    activeHint={activeHint}
                    burnedCell={burnedCell}
                    guardianWatching={session.mode === 'SOLEIL' && guardianPhase === 'WATCHING'}
                  />
                )}
              </div>

              {/* Number Pad with remaining counter */}
              <div className="numpad-row" role="group" aria-label="Pavé de saisie des chiffres 1 à 9">
                {[1, 2, 3, 4, 5, 6, 7, 8, 9].map((n) => {
                  const left = countRemainingDigits(n);
                  return (
                    <button
                      key={n}
                      type="button"
                      className={`numpad-btn ${left === 0 ? 'numpad-complete' : ''}`}
                      onClick={() => handleDigitInput(n)}
                      aria-label={`Chiffre ${n}, ${left} restant${left > 1 ? 's' : ''}`}
                    >
                      <span className="numpad-digit">{n}</span>
                      <span className="numpad-rem" aria-hidden="true">
                        {left}
                      </span>
                    </button>
                  );
                })}
                <button
                  type="button"
                  className="numpad-btn numpad-erase"
                  onClick={() => handleDigitInput(0)}
                >
                  Gomme
                </button>
              </div>
            </div>

            {/* Right Artisan Desk Controls & Telemetry */}
            <aside className="play-right-sidebar" aria-label="Tableau de bord et outils">
              <div className="panel-surface stats-ledger">
                <div className="stat-item">
                  <span className="stat-label">Score Solaire</span>
                  <strong className="stat-value">{session.score}</strong>
                </div>
                <div className="stat-item">
                  <span className="stat-label">Temps</span>
                  <strong className="stat-value">{formatClock(elapsedSeconds)}</strong>
                </div>
                <div className="stat-item">
                  <span className="stat-label">Progression</span>
                  <strong className="stat-value">{filledCellsCount} / 81</strong>
                </div>
                <div className="stat-item">
                  <span className="stat-label">Erreurs</span>
                  <strong className="stat-value">{session.mistakes}</strong>
                </div>
              </div>

              <div className="panel-surface tools-box">
                <h2>Outils d’Atelier</h2>
                <div className="tools-grid">
                  <button
                    type="button"
                    aria-pressed={notesMode}
                    className={`tool-btn ${notesMode ? 'tool-btn-active' : ''}`}
                    onClick={() => setNotesMode((v) => !v)}
                  >
                    <span>Notes crayon</span>
                    <small>{notesMode ? 'Activées' : 'Désactivées'}</small>
                  </button>

                  <button
                    type="button"
                    className="tool-btn"
                    onClick={handleSmartHint}
                    disabled={session.completed}
                  >
                    <span>Indice logique</span>
                    <small>-60 pts ({session.hintsUsed})</small>
                  </button>

                  <button
                    type="button"
                    className="tool-btn"
                    onClick={handleUndo}
                    disabled={undoStack.length === 0}
                  >
                    <span>Annuler</span>
                    <small>{undoStack.length} coup{undoStack.length > 1 ? 's' : ''}</small>
                  </button>

                  <button
                    type="button"
                    className="tool-btn"
                    onClick={handleRedo}
                    disabled={redoStack.length === 0}
                  >
                    <span>Rétablir</span>
                    <small>{redoStack.length}</small>
                  </button>
                </div>

                <button
                  type="button"
                  className="btn-ghost full-width-btn"
                  onClick={() => setPaused((p) => !p)}
                >
                  {paused ? 'Reprendre le cadran' : 'Mettre en pause'}
                </button>
              </div>

              <div className="panel-surface shortcut-note">
                <h3>Navigation Clavier</h3>
                <ul>
                  <li>Flèches directionnelles pour parcourir les 81 tuiles</li>
                  <li>Touches <code>1</code> à <code>9</code> pour graver un chiffre</li>
                  <li><code>Retour arrière</code> ou <code>Suppr</code> pour effacer</li>
                </ul>
              </div>
            </aside>
          </div>
        )}

        {activeTab === 'ARENE' && <ArenaView backendOnline={backendInfo.online} />}
        {activeTab === 'SOLVEUR' && <SolverStudioView />}
        {activeTab === 'CLASSEMENT' && <LeaderboardView />}
      </main>

      <footer className="site-footer">
        <p>
          1, 2, 3, Soleil ! — Atelier Sudoku Full-Stack (Moteur Java 25 &amp; Interface React TypeScript). Édition console disponible via{' '}
          <code>java SudokuConsole</code>.
        </p>
      </footer>

      {/* Native Modal Dialog: Rules (Modern Web Guidance: no role="dialog", no aria-modal, h1 title) */}
      <dialog ref={rulesDialogRef} aria-labelledby="rules-dialog-title" className="atelier-dialog">
        <h1 id="rules-dialog-title">Règles de « 1, 2, 3, Soleil ! »</h1>
        <div className="dialog-body">
          <p>
            Cette création unit la rigueur déductive du <strong>Sudoku à solution unique</strong> à la tension du jeu de cour
            français <strong>1, 2, 3, Soleil !</strong>
          </p>
          <ol>
            <li>
              <strong>1… 2… (Voie libre) :</strong> Le Gardien du Cadran vous tourne le dos. Remplissez les lignes,
              colonnes et cadrans 3×3 avec les chiffres de 1 à 9 sans doublon (+35 pts par chiffre exact).
            </li>
            <li>
              <strong>3… (Alerte ambrée) :</strong> L’ombre tourne vers le zénith — terminez vite votre geste !
            </li>
            <li>
              <strong>SOLEIL ! (Figez tout) :</strong> L’œil solaire observe le plateau. Si vous posez ou effacez un chiffre
              pendant cette phase, le Soleil vous inflige une <em>brûlure</em> (-120 pts et une case précédemment remplie s’évapore).
            </li>
          </ol>
          <p>
            Vous préférez réfléchir au calme ? Basculez sur le mode <strong>Classique</strong> ou relevez le{' '}
            <strong>Quotidien</strong> (identique pour tous les joueurs aujourd’hui).
          </p>
        </div>
        <form method="dialog" className="dialog-actions">
          <button value="close" className="btn-primary" autoFocus>
            Compris, retourner au plateau
          </button>
        </form>
      </dialog>

      {/* Native Modal Dialog: Settings with 3-state color-scheme override per Modern Web Guidance */}
      <dialog ref={settingsDialogRef} aria-labelledby="settings-dialog-title" className="atelier-dialog">
        <h1 id="settings-dialog-title">Réglages de l’Atelier</h1>
        <div className="dialog-body">
          <fieldset className="settings-fieldset">
            <legend>Apparence lumineuse</legend>
            <div className="radio-stack">
              <label htmlFor="scheme-system" className="radio-row">
                <input
                  id="scheme-system"
                  type="radio"
                  name="color-scheme-choice"
                  checked={schemePref === 'system'}
                  onChange={() => setSchemePref('system')}
                />
                <span>Système (actuellement {systemIsDark ? 'sombre' : 'clair'})</span>
              </label>
              <label htmlFor="scheme-light" className="radio-row">
                <input
                  id="scheme-light"
                  type="radio"
                  name="color-scheme-choice"
                  checked={schemePref === 'light'}
                  onChange={() => setSchemePref('light')}
                />
                <span>Chaux solaire (Clair)</span>
              </label>
              <label htmlFor="scheme-dark" className="radio-row">
                <input
                  id="scheme-dark"
                  type="radio"
                  name="color-scheme-choice"
                  checked={schemePref === 'dark'}
                  onChange={() => setSchemePref('dark')}
                />
                <span>Crépuscule d’indigo (Sombre)</span>
              </label>
            </div>
          </fieldset>

          <div className="settings-row">
            <label htmlFor="audio-toggle">Acoustique du cadran (Web Audio)</label>
            <input
              id="audio-toggle"
              type="checkbox"
              checked={soundEnabled}
              onChange={(e) => setSoundEnabled(e.target.checked)}
            />
          </div>
        </div>
        <form method="dialog" className="dialog-actions">
          <button value="close" className="btn-primary" autoFocus>
            Fermer les réglages
          </button>
        </form>
      </dialog>

      {/* Native Modal Dialog: Victory & Leaderboard Submission */}
      <dialog ref={victoryDialogRef} aria-labelledby="victory-dialog-title" className="atelier-dialog">
        <h1 id="victory-dialog-title">Cadran Solaire Complété !</h1>
        {session && (
          <div className="dialog-body">
            <p>
              Vous avez résolu la grille <strong>{session.difficultyLabel}</strong> en{' '}
              <strong>{formatClock(elapsedSeconds)}</strong> avec un score final de{' '}
              <strong>{session.score} points</strong>.
            </p>

            {!scoreSaved ? (
              <form onSubmit={handleSaveVictoryScore} className="victory-save-form">
                <label htmlFor="winner-name-input">Inscrire votre nom sur le palmarès</label>
                <div className="victory-input-row">
                  <input
                    id="winner-name-input"
                    type="text"
                    required
                    maxLength={24}
                    autoComplete="nickname"
                    value={winnerName}
                    onChange={(e) => setWinnerName(e.target.value)}
                  />
                  <button type="submit" className="btn-primary">
                    Graver le score
                  </button>
                </div>
              </form>
            ) : (
              <p className="inline-feedback feedback-success">
                Votre score a été gravé au Palmarès Solaire !
              </p>
            )}
          </div>
        )}
        <form method="dialog" className="dialog-actions">
          <button
            value="new"
            className="btn-secondary"
            onClick={() => launchGame(mode, difficulty)}
          >
            Lancer une nouvelle grille
          </button>
          <button value="close" className="btn-ghost">
            Contempler la grille
          </button>
        </form>
      </dialog>
    </>
  );
};
