import React, { useRef } from 'react';
import type { ConflictCell, HintResponse } from '../types';

interface SudokuBoardProps {
  initialGrid: number[][];
  currentGrid: number[][];
  notes?: Record<string, number[]>;
  selectedCell: [number, number];
  onSelectCell: (row: number, col: number) => void;
  onInputDigit: (digit: number) => void;
  conflicts?: ConflictCell[];
  activeHint?: HintResponse | null;
  burnedCell?: [number, number] | null;
  guardianWatching?: boolean;
  disabled?: boolean;
}

/**
 * Accessible 9x9 Sundial Ceramic Sudoku Board implementing the WAI-ARIA `grid` role,
 * roving `tabIndex`, and edge-based live geometry spatial navigation per Modern Web Guidance.
 */
export const SudokuBoard: React.FC<SudokuBoardProps> = ({
  initialGrid,
  currentGrid,
  notes = {},
  selectedCell,
  onSelectCell,
  onInputDigit,
  conflicts = [],
  activeHint = null,
  burnedCell = null,
  guardianWatching = false,
  disabled = false,
}) => {
  const gridRef = useRef<HTMLDivElement>(null);
  const [selR, selC] = selectedCell;
  const selectedVal = currentGrid[selR]?.[selC] ?? 0;

  const conflictSet = new Set(conflicts.map((c) => `${c.row},${c.col}`));

  const handleSpatialKeyDown = (e: React.KeyboardEvent<HTMLDivElement>) => {
    if (disabled) return;
    if (e.ctrlKey || e.altKey || e.metaKey || e.defaultPrevented) return;

    // Digit entry 1..9 or Delete/Backspace/0
    if (/^[1-9]$/.test(e.key)) {
      e.preventDefault();
      onInputDigit(Number(e.key));
      return;
    }
    if (e.key === 'Backspace' || e.key === 'Delete' || e.key === '0') {
      e.preventDefault();
      onInputDigit(0);
      return;
    }

    const dirMap: Record<string, 'up' | 'down' | 'left' | 'right'> = {
      ArrowUp: 'up',
      ArrowDown: 'down',
      ArrowLeft: 'left',
      ArrowRight: 'right',
    };
    const dir = dirMap[e.key];
    if (!dir || !gridRef.current) return;

    const activeEl = document.activeElement as HTMLElement | null;
    if (!activeEl || !gridRef.current.contains(activeEl) || !activeEl.dataset.cell) return;

    // Edge-based live bounding geometry candidate search (Modern Web Guidance: spatial-navigation)
    const candidates = Array.from(
      gridRef.current.querySelectorAll<HTMLButtonElement>('button[data-cell]')
    ).filter((el) => el !== activeEl && (typeof el.checkVisibility !== 'function' || el.checkVisibility()));

    const cur = activeEl.getBoundingClientRect();
    const tol = 2;

    const inDir = candidates
      .map((el) => ({ el, r: el.getBoundingClientRect() }))
      .filter(({ r }) => {
        if (dir === 'right') return r.left >= cur.right - tol;
        if (dir === 'left') return r.right <= cur.left + tol;
        if (dir === 'down') return r.top >= cur.bottom - tol;
        return r.bottom <= cur.top + tol;
      });

    // Preserve native viewport scrolling if at boundary (no candidate in pressed direction)
    if (inDir.length === 0) return;

    const overlapsPerp = ({ r }: { r: DOMRect }) => {
      if (dir === 'left' || dir === 'right') {
        return Math.min(r.bottom, cur.bottom) - Math.max(r.top, cur.top) > tol;
      }
      return Math.min(r.right, cur.right) - Math.max(r.left, cur.left) > tol;
    };

    const navGap = (r: DOMRect) => {
      if (dir === 'right') return Math.max(0, r.left - cur.right);
      if (dir === 'left') return Math.max(0, cur.left - r.right);
      if (dir === 'down') return Math.max(0, r.top - cur.bottom);
      return Math.max(0, cur.top - r.bottom);
    };

    const perpOffset = (r: DOMRect) => {
      const curCx = (cur.left + cur.right) / 2;
      const curCy = (cur.top + cur.bottom) / 2;
      const rCx = (r.left + r.right) / 2;
      const rCy = (r.top + r.bottom) / 2;
      return dir === 'left' || dir === 'right' ? Math.abs(rCy - curCy) : Math.abs(rCx - curCx);
    };

    const aligned = inDir.filter(overlapsPerp);
    let chosen: HTMLButtonElement | null = null;

    if (aligned.length > 0) {
      aligned.sort((a, b) => navGap(a.r) - navGap(b.r) || perpOffset(a.r) - perpOffset(b.r));
      chosen = aligned[0].el;
    } else {
      inDir.sort((a, b) => navGap(a.r) + 3 * perpOffset(a.r) - (navGap(b.r) + 3 * perpOffset(b.r)));
      chosen = inDir[0].el;
    }

    if (chosen && chosen.dataset.cell) {
      e.preventDefault();
      const [nr, nc] = chosen.dataset.cell.split(',').map(Number);
      onSelectCell(nr, nc);
      chosen.focus();
      chosen.scrollIntoView({ block: 'nearest', inline: 'nearest' });
    }
  };

  return (
    <div
      ref={gridRef}
      role="grid"
      aria-label="Grille de Sudoku Solaire 9 par 9"
      className={`sudoku-board ${guardianWatching ? 'board-watching' : ''}`}
      onKeyDown={handleSpatialKeyDown}
    >
      {currentGrid.map((rowArr, r) => (
        <div key={r} role="row" className="sudoku-row">
          {rowArr.map((val, c) => {
            const isInitial = initialGrid[r][c] !== 0;
            const isSelected = r === selR && c === selC;
            const sameUnit =
              r === selR ||
              c === selC ||
              (Math.floor(r / 3) === Math.floor(selR / 3) && Math.floor(c / 3) === Math.floor(selC / 3));
            const sameDigit = selectedVal !== 0 && val === selectedVal && !isSelected;
            const hasConflict = conflictSet.has(`${r},${c}`);
            const isHintTarget = activeHint?.row === r && activeHint?.col === c;
            const isBurned = burnedCell?.[0] === r && burnedCell?.[1] === c;
            const cellNotes = notes[`${r},${c}`] ?? [];

            const classes = [
              'sudoku-cell',
              isInitial ? 'cell-initial' : 'cell-player',
              isSelected ? 'cell-selected' : '',
              !isSelected && sameUnit ? 'cell-related' : '',
              sameDigit ? 'cell-same-digit' : '',
              hasConflict ? 'cell-conflict' : '',
              isHintTarget ? 'cell-hint' : '',
              isBurned ? 'cell-burned' : '',
              c % 3 === 2 && c !== 8 ? 'border-right-bold' : '',
              r % 3 === 2 && r !== 8 ? 'border-bottom-bold' : '',
            ]
              .filter(Boolean)
              .join(' ');

            const ariaLabel = `Ligne ${r + 1}, Colonne ${c + 1}, ${
              val === 0
                ? cellNotes.length > 0
                  ? `vide, notes ${cellNotes.join(' ')}`
                  : 'vide'
                : `${val}${isInitial ? ' (indice initial)' : ''}`
            }${hasConflict ? ', en conflit' : ''}`;

            return (
              <div key={c} role="gridcell" className="sudoku-gridcell-wrap">
                <button
                  type="button"
                  data-cell={`${r},${c}`}
                  tabIndex={isSelected ? 0 : -1}
                  aria-label={ariaLabel}
                  aria-selected={isSelected}
                  className={classes}
                  onClick={() => onSelectCell(r, c)}
                >
                  {val !== 0 ? (
                    <span className="cell-digit">{val}</span>
                  ) : cellNotes.length > 0 ? (
                    <span className="cell-notes" aria-hidden="true">
                      {[1, 2, 3, 4, 5, 6, 7, 8, 9].map((n) => (
                        <span key={n} className="note-num">
                          {cellNotes.includes(n) ? n : ''}
                        </span>
                      ))}
                    </span>
                  ) : null}
                </button>
              </div>
            );
          })}
        </div>
      ))}
    </div>
  );
};
