import React, { useEffect, useState } from 'react';
import { createOrJoinArenaRoom, sendArenaMove, subscribeToArenaEvents } from '../api';
import { soleilAudio } from '../sound';
import type { Difficulty, SoleilRoomState } from '../types';
import { SudokuBoard } from './SudokuBoard';
import { SunGuardianDial } from './SunGuardianDial';

interface ArenaViewProps {
  backendOnline: boolean;
}

export const ArenaView: React.FC<ArenaViewProps> = ({ backendOnline }) => {
  const [playerName, setPlayerName] = useState(() => localStorage.getItem('soleil-player-name') || 'Akram');
  const [joinCode, setJoinCode] = useState('');
  const [difficulty, setDifficulty] = useState<Difficulty>('MOYEN');
  const [room, setRoom] = useState<SoleilRoomState | null>(null);
  const [selectedCell, setSelectedCell] = useState<[number, number]>([4, 4]);
  const [bannerMsg, setBannerMsg] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (!room) return;
    const unsubscribe = subscribeToArenaEvents(
      room.code,
      (nextState, eventName) => {
        setRoom((prev) => {
          if (eventName === 'guardian_phase' && prev?.guardianPhase !== nextState.guardianPhase) {
            if (nextState.guardianPhase === 'WATCHING') soleilAudio.playSoleilTurn();
            else if (nextState.guardianPhase === 'WARNING') soleilAudio.playCountBeat(3);
            else soleilAudio.playCountBeat(1);
          }
          return nextState;
        });
      },
      () => {}
    );
    return unsubscribe;
  }, [room?.code]);

  const handleEnterRoom = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!playerName.trim()) return;
    setBusy(true);
    setBannerMsg(null);
    try {
      localStorage.setItem('soleil-player-name', playerName.trim());
      const state = await createOrJoinArenaRoom({
        code: joinCode.trim() || undefined,
        difficulty,
        playerName: playerName.trim(),
      });
      setRoom(state);
    } catch (err) {
      setBannerMsg(err instanceof Error ? err.message : 'Impossible de rejoindre l’arène.');
    } finally {
      setBusy(false);
    }
  };

  const handleDigit = async (digit: number) => {
    if (!room) return;
    const [r, c] = selectedCell;
    if (room.initialGrid[r][c] !== 0) {
      setBannerMsg('Cette case fait partie des indices gravés au départ.');
      return;
    }
    try {
      const res = await sendArenaMove(room.code, {
        playerName: playerName.trim(),
        row: r,
        col: c,
        value: digit,
      });
      setRoom(res.room);
      if (res.caughtBySoleil || res.frozen) {
        soleilAudio.playPenaltyStrike();
        setBannerMsg(res.reason ?? 'Pétrifié par le Soleil !');
      } else if (res.correct === false) {
        soleilAudio.playPenaltyStrike();
        setBannerMsg(res.reason ?? 'Chiffre erroné.');
      } else {
        soleilAudio.playTilePlace(digit || 3);
        setBannerMsg(null);
      }
    } catch (err) {
      setBannerMsg(err instanceof Error ? err.message : 'Erreur réseau avec l’arène.');
    }
  };

  if (!backendOnline) {
    return (
      <section className="panel-surface arena-offline-box">
        <h2>Arène Multijoueur Temps Réel (SSE)</h2>
        <p>
          L’arène multijoueur synchronise le Gardien « 1, 2, 3, Soleil ! » entre tous les joueurs via le serveur Java 25.
          Démarrez le serveur backend (<code>./scripts/start.ps1</code> ou <code>java -cp backend/out/classes com.soleil.SoleilServerMain</code>)
          pour ouvrir un salon partagé.
        </p>
      </section>
    );
  }

  if (!room) {
    return (
      <section className="panel-surface arena-lobby">
        <div className="arena-lobby-intro">
          <h2>Arène Solaire en Direct</h2>
          <p>
            Affrontez ou coopérez avec d’autres joueurs sur la même grille en temps réel. Le serveur Java orchestre
            le rythme du Gardien : si vous jouez pendant <strong>SOLEIL !</strong>, votre curseur est pétrifié 4,5 secondes.
          </p>
        </div>

        <form onSubmit={handleEnterRoom} className="arena-form">
          <div className="field-group">
            <label htmlFor="arena-player">Votre nom d’artisan</label>
            <input
              id="arena-player"
              type="text"
              required
              maxLength={24}
              autoComplete="nickname"
              value={playerName}
              onChange={(e) => setPlayerName(e.target.value)}
            />
          </div>

          <div className="field-group">
            <label htmlFor="arena-code">Code d’arène (laisser vide pour créer un nouveau salon)</label>
            <input
              id="arena-code"
              type="text"
              placeholder="Ex: SOL-7K9P"
              value={joinCode}
              onChange={(e) => setJoinCode(e.target.value.toUpperCase())}
            />
          </div>

          <div className="field-group">
            <label htmlFor="arena-diff">Difficulté du salon créé</label>
            <select
              id="arena-diff"
              value={difficulty}
              onChange={(e) => setDifficulty(e.target.value as Difficulty)}
            >
              <option value="FACILE">Facile (44 indices)</option>
              <option value="MOYEN">Moyen (34 indices)</option>
              <option value="DIFFICILE">Difficile (27 indices)</option>
              <option value="SOLAIRE">Solaire (23 indices)</option>
            </select>
          </div>

          {bannerMsg && <p className="inline-feedback feedback-error" role="alert">{bannerMsg}</p>}

          <button type="submit" className="btn-primary" disabled={busy}>
            {joinCode.trim() ? `Rejoindre l’arène ${joinCode.trim()}` : 'Ouvrir une nouvelle arène'}
          </button>
        </form>
      </section>
    );
  }

  const me = room.players.find((p) => p.playerName === playerName.trim());

  return (
    <div className="arena-active-layout">
      <div className="arena-board-col">
        <div className="arena-room-bar">
          <div>
            <span className="room-code-badge">Salon {room.code}</span>
            <span className="room-diff-text">Difficulté {room.difficulty}</span>
          </div>
          <button type="button" className="btn-ghost" onClick={() => setRoom(null)}>
            Quitter le salon
          </button>
        </div>

        <SunGuardianDial
          active={true}
          phase={room.guardianPhase}
          chantText={room.chantText}
          progressRatio={Math.min(1, room.phaseRemainingMs / 4500)}
          strikes={me?.strikes ?? 0}
        />

        {bannerMsg && (
          <div className="inline-feedback feedback-error" role="alert">
            {bannerMsg}
          </div>
        )}

        {room.completed && (
          <div className="inline-feedback feedback-success" role="status">
            Grille d’arène entièrement résolue ! Félicitations à tous les artisans du salon.
          </div>
        )}

        <SudokuBoard
          initialGrid={room.initialGrid}
          currentGrid={room.sharedGrid}
          selectedCell={selectedCell}
          onSelectCell={(r, c) => setSelectedCell([r, c])}
          onInputDigit={handleDigit}
          guardianWatching={room.guardianPhase === 'WATCHING'}
        />

        <div className="numpad-row" role="group" aria-label="Pavé numérique de l’arène">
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

      <aside className="panel-surface arena-players-sidebar" aria-label="Joueurs connectés au salon">
        <h3>Artisans en lice ({room.players.length})</h3>
        <p className="sidebar-hint">Partagez le code <strong>{room.code}</strong> dans un autre onglet pour jouer à plusieurs en direct.</p>
        <ul className="arena-player-list" role="list">
          {room.players.map((p) => (
            <li key={p.playerName} className={`arena-player-item ${p.frozenRemainingMs > 0 ? 'player-frozen' : ''}`}>
              <div className="player-main">
                <strong>{p.playerName}</strong>
                <span>{p.cellsSolved} cases · {p.strikes} brûlure{p.strikes > 1 ? 's' : ''}</span>
              </div>
              <div className="player-score-col">
                <span className="player-pts">{p.score} pts</span>
                {p.frozenRemainingMs > 0 && <span className="frozen-tag">Figé</span>}
              </div>
            </li>
          ))}
        </ul>
      </aside>
    </div>
  );
};
