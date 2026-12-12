import React, { useEffect, useState } from 'react';
import { fetchLeaderboard } from '../api';
import type { LeaderboardEntry } from '../types';

export const LeaderboardView: React.FC = () => {
  const [filter, setFilter] = useState<string>('ALL');
  const [entries, setEntries] = useState<LeaderboardEntry[]>([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let active = true;
    setLoading(true);
    fetchLeaderboard(filter).then((data) => {
      if (active) {
        setEntries(data);
        setLoading(false);
      }
    });
    return () => {
      active = false;
    };
  }, [filter]);

  const formatTime = (sec: number) => {
    const m = Math.floor(sec / 60);
    const s = sec % 60;
    return `${m}m ${String(s).padStart(2, '0')}s`;
  };

  return (
    <section className="panel-surface leaderboard-section">
      <div className="leaderboard-header">
        <div>
          <h2>Palmarès du Cadran Solaire</h2>
          <p>Les meilleures résolutions enregistrées par l’atelier (persistées sur le serveur Java).</p>
        </div>

        <div className="filter-pills" role="group" aria-label="Filtrer le palmarès par mode">
          {[
            { id: 'ALL', label: 'Tous les modes' },
            { id: 'SOLEIL', label: '1, 2, 3, Soleil !' },
            { id: 'QUOTIDIEN', label: 'Défi Quotidien' },
            { id: 'CLASSIQUE', label: 'Classique' },
          ].map((f) => (
            <button
              key={f.id}
              type="button"
              aria-pressed={filter === f.id}
              className={`pill-btn ${filter === f.id ? 'pill-active' : ''}`}
              onClick={() => setFilter(f.id)}
            >
              {f.label}
            </button>
          ))}
        </div>
      </div>

      {loading ? (
        <progress aria-label="Chargement du palmarès" />
      ) : entries.length === 0 ? (
        <p className="empty-state">Aucun score enregistré pour ce mode. Remportez une partie pour inaugurer la stèle !</p>
      ) : (
        <div className="table-scroll">
          <table className="leaderboard-table">
            <caption>Classement des meilleures parties par score décroissant</caption>
            <thead>
              <tr>
                <th scope="col">Rang</th>
                <th scope="col">Artisan</th>
                <th scope="col">Mode</th>
                <th scope="col">Difficulté</th>
                <th scope="col">Temps</th>
                <th scope="col">Erreurs / Brûlures</th>
                <th scope="col">Score</th>
              </tr>
            </thead>
            <tbody>
              {entries.map((e, idx) => (
                <tr key={e.id}>
                  <td>{idx + 1}</td>
                  <th scope="row">{e.playerName}</th>
                  <td>{e.mode}</td>
                  <td>{e.difficulty}</td>
                  <td>{formatTime(e.elapsedSeconds)}</td>
                  <td>
                    {e.mistakes} err. · {e.soleilStrikes} brûl.
                  </td>
                  <td className="score-cell">{e.score} pts</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
};
