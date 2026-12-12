import React, { useState } from 'react';
import { hintCustomBoard, solveCustomBoard } from '../api';
import type { ConflictCell, HintResponse } from '../types';
import { SudokuBoard } from './SudokuBoard';

const CLASSIC_PRESET: number[][] = [
  [5, 3, 0, 0, 7, 0, 0, 0, 0],
  [6, 0, 0, 1, 9, 5, 0, 0, 0],
  [0, 9, 8, 0, 0, 0, 0, 6, 0],
  [8, 0, 0, 0, 6, 0, 0, 0, 3],
  [4, 0, 0, 8, 0, 3, 0, 0, 1],
  [7, 0, 0, 0, 2, 0, 0, 0, 6],
  [0, 6, 0, 0, 0, 0, 2, 8, 0],
  [0, 0, 0, 4, 1, 9, 0, 0, 5],
  [0, 0, 0, 0, 8, 0, 0, 7, 9],
];

const EMPTY_BOARD = () => Array.from({ length: 9 }, () => Array(9).fill(0));

export const SolverStudioView: React.FC = () => {
  const [board, setBoard] = useState<number[][]>(() => CLASSIC_PRESET.map((r) => [...r]));
  const [selectedCell, setSelectedCell] = useState<[number, number]>([0, 2]);
  const [conflicts, setConflicts] = useState<ConflictCell[]>([]);
  const [hint, setHint] = useState<HintResponse | null>(null);
  const [statusMessage, setStatusMessage] = useState<string>(
    'Saisissez n’importe quelle grille issue d’un journal ou testez notre exemple pour analyser son unicité ou obtenir une étape logique.'
  );

  const handleDigit = (digit: number) => {
    const [r, c] = selectedCell;
    setBoard((prev) => {
      const copy = prev.map((row) => [...row]);
      copy[r][c] = digit;
      return copy;
    });
    setHint(null);
    setConflicts([]);
  };

  const handleSolveAll = async () => {
    setHint(null);
    const res = await solveCustomBoard(board);
    if (!res.solvable || !res.solution) {
      setConflicts(res.conflicts ?? []);
      setStatusMessage(
        res.conflicts && res.conflicts.length > 0
          ? `Grille contradictoire : ${res.conflicts[0].reason}.`
          : 'Aucune solution valide n’existe pour cette configuration.'
      );
      return;
    }
    setConflicts([]);
    setBoard(res.solution);
    setStatusMessage(
      res.unique
        ? 'Grille résolue ! Le moteur confirme que la solution était strictement unique.'
        : 'Grille résolue (attention : la grille initiale admettait plusieurs solutions).'
    );
  };

  const handleNextLogicalStep = async () => {
    try {
      const h = await hintCustomBoard(board);
      setHint(h);
      setSelectedCell([h.row, h.col]);
      setStatusMessage(`${h.technique} — ${h.explanation}`);
    } catch (err) {
      setStatusMessage(err instanceof Error ? err.message : 'Aucun indice applicable.');
    }
  };

  const applyHintMove = () => {
    if (!hint) return;
    setBoard((prev) => {
      const next = prev.map((r) => [...r]);
      next[hint.row][hint.col] = hint.value;
      return next;
    });
    setHint(null);
  };

  return (
    <div className="solver-layout">
      <div className="solver-board-col">
        <SudokuBoard
          initialGrid={EMPTY_BOARD()}
          currentGrid={board}
          selectedCell={selectedCell}
          onSelectCell={(r, c) => setSelectedCell([r, c])}
          onInputDigit={handleDigit}
          conflicts={conflicts}
          activeHint={hint}
        />

        <div className="numpad-row" role="group" aria-label="Pavé numérique de l’atelier solveur">
          {[1, 2, 3, 4, 5, 6, 7, 8, 9].map((n) => (
            <button key={n} type="button" className="numpad-btn" onClick={() => handleDigit(n)}>
              {n}
            </button>
          ))}
          <button type="button" className="numpad-btn numpad-erase" onClick={() => handleDigit(0)}>
            Effacer
          </button>
        </div>
      </div>

      <aside className="panel-surface solver-controls-col">
        <h2>Atelier d’Analyse &amp; Solveur</h2>
        <p className="solver-status" role="status">{statusMessage}</p>

        {hint && (
          <div className="hint-callout">
            <strong>{hint.technique}</strong>
            <p>{hint.explanation}</p>
            <button type="button" className="btn-secondary" onClick={applyHintMove}>
              Inscrire {hint.value} en L{hint.row + 1}·C{hint.col + 1}
            </button>
          </div>
        )}

        <div className="solver-actions-stack">
          <button type="button" className="btn-primary" onClick={handleNextLogicalStep}>
            Révéler la prochaine déduction logique
          </button>
          <button type="button" className="btn-secondary" onClick={handleSolveAll}>
            Résoudre toute la grille &amp; vérifier l’unicité
          </button>
          <button
            type="button"
            className="btn-ghost"
            onClick={() => {
              setBoard(CLASSIC_PRESET.map((r) => [...r]));
              setConflicts([]);
              setHint(null);
              setStatusMessage('Grille classique chargée.');
            }}
          >
            Charger la grille d’exemple
          </button>
          <button
            type="button"
            className="btn-ghost"
            onClick={() => {
              setBoard(EMPTY_BOARD());
              setConflicts([]);
              setHint(null);
              setStatusMessage('Grille vierge prête à recevoir vos chiffres.');
            }}
          >
            Vider entièrement le plateau
          </button>
        </div>
      </aside>
    </div>
  );
};
