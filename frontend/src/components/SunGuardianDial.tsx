import React from 'react';
import type { GuardianPhase } from '../types';

interface SunGuardianDialProps {
  phase: GuardianPhase;
  chantText: string;
  progressRatio: number; // 0..1 within current phase
  strikes: number;
  active: boolean;
}

/**
 * Signature visual centerpiece: The Provençal Sundial Guardian ("Le Gardien du Cadran").
 * Animates between:
 *  - COUNTING ("1… 2…") -> Calm cobalt & warm ochre rays, back turned (safe to place digits)
 *  - WARNING ("3…")     -> Amber pulse, shadow rotating toward zenith
 *  - WATCHING ("SOLEIL !") -> Blazing carmine eye open! Any move triggers penalty!
 */
export const SunGuardianDial: React.FC<SunGuardianDialProps> = ({
  phase,
  chantText,
  progressRatio,
  strikes,
  active,
}) => {
  if (!active) {
    return (
      <div className="guardian-banner guardian-serene">
        <div className="guardian-emblem" aria-hidden="true">
          <svg viewBox="0 0 64 64" width="44" height="44">
            <circle cx="32" cy="32" r="26" fill="none" stroke="currentColor" strokeWidth="2.2" strokeDasharray="4 3" />
            <circle cx="32" cy="32" r="12" fill="var(--ochre)" />
            <line x1="32" y1="8" x2="32" y2="20" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" />
          </svg>
        </div>
        <div className="guardian-copy">
          <p className="guardian-state-title">Cadran Serein — Sans Gardien</p>
          <p className="guardian-state-desc">Prenez votre temps pour déduire chaque chiffre à l’ombre de l’atelier.</p>
        </div>
      </div>
    );
  }

  const clamped = Math.max(0, Math.min(1, progressRatio));
  const circumference = 2 * Math.PI * 25;
  const dashOffset = circumference * (1 - clamped);

  return (
    <div
      className={`guardian-banner guardian-${phase.toLowerCase()}`}
      data-phase={phase}
    >
      <div className="guardian-dial-svg" aria-hidden="true">
        <svg viewBox="0 0 64 64" width="58" height="58">
          <circle
            cx="32"
            cy="32"
            r="25"
            fill="none"
            stroke="var(--border-subtle)"
            strokeWidth="4"
          />
          <circle
            cx="32"
            cy="32"
            r="25"
            fill="none"
            stroke="currentColor"
            strokeWidth="4"
            strokeLinecap="round"
            strokeDasharray={circumference}
            strokeDashoffset={dashOffset}
            transform="rotate(-90 32 32)"
          />
          {phase === 'WATCHING' ? (
            /* Blazing Open Sun Eye */
            <g>
              <path
                d="M16 32 Q32 18 48 32 Q32 46 16 32 Z"
                fill="var(--paper)"
                stroke="currentColor"
                strokeWidth="2.5"
              />
              <circle cx="32" cy="32" r="5.5" fill="var(--carmine)" />
              <circle cx="33.5" cy="30.5" r="1.8" fill="var(--paper)" />
            </g>
          ) : (
            /* Sundial Gnomon Turned Away */
            <g>
              <circle cx="32" cy="32" r="11" fill="currentColor" opacity="0.22" />
              <line
                x1="32"
                y1="32"
                x2={32 + 13 * Math.cos((clamped * Math.PI * 2) - Math.PI / 2)}
                y2={32 + 13 * Math.sin((clamped * Math.PI * 2) - Math.PI / 2)}
                stroke="currentColor"
                strokeWidth="2.8"
                strokeLinecap="round"
              />
              <circle cx="32" cy="32" r="3" fill="currentColor" />
            </g>
          )}
        </svg>
      </div>

      <div className="guardian-copy">
        <div className="guardian-chant-row">
          <span className="guardian-chant">{chantText}</span>
          <span className="guardian-pill">
            {phase === 'COUNTING' && 'Voie libre — Posez vos chiffres'}
            {phase === 'WARNING' && 'Imminent — Préparez-vous à figer !'}
            {phase === 'WATCHING' && 'FIGEZ TOUT — Ne jouez aucun coup !'}
          </span>
        </div>
        <p className="guardian-state-desc">
          {phase === 'WATCHING'
            ? 'Le Soleil regarde la grille : tout chiffre posé maintenant brûle une case et retire 120 pts.'
            : 'Le Gardien compte face au mur. Remplissez un maximum de cases avant qu’il ne se retourne !'}
        </p>
      </div>

      <div className="guardian-strikes" aria-label={`Coups de soleil reçus : ${strikes}`}>
        <span className="strikes-count">{strikes}</span>
        <span className="strikes-unit">Brûlure{strikes > 1 ? 's' : ''}</span>
      </div>
    </div>
  );
};
