/**
 * Gentle procedural Web Audio synthesizer for "1, 2, 3, Soleil !" acoustic feedback.
 * Zero external audio files required; respects user mute toggle.
 */
class SoleilAudio {
  private ctx: AudioContext | null = null;
  public enabled = true;

  private ensureContext(): AudioContext | null {
    if (!this.enabled || typeof window === 'undefined') return null;
    if (!this.ctx) {
      const AudioCtx = window.AudioContext || (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
      if (AudioCtx) {
        this.ctx = new AudioCtx();
      }
    }
    if (this.ctx && this.ctx.state === 'suspended') {
      this.ctx.resume().catch(() => {});
    }
    return this.ctx;
  }

  playTilePlace(pitchIndex = 4) {
    const ctx = this.ensureContext();
    if (!ctx) return;
    const freqs = [330, 370, 392, 440, 494, 523.25, 587.33, 659.25, 783.99];
    const freq = freqs[Math.max(0, Math.min(8, pitchIndex - 1))] ?? 440;
    this.tone(freq, 0.09, 'triangle', 0.08);
  }

  playCountBeat(step: 1 | 2 | 3) {
    const map = { 1: 392, 2: 440, 3: 523.25 };
    this.tone(map[step], 0.07, 'sine', 0.06);
  }

  playSoleilTurn() {
    this.tone(587.33, 0.14, 'sawtooth', 0.07);
    setTimeout(() => this.tone(880, 0.22, 'triangle', 0.09), 75);
  }

  playPenaltyStrike() {
    this.tone(185, 0.22, 'sawtooth', 0.11);
    setTimeout(() => this.tone(138.59, 0.28, 'sawtooth', 0.11), 110);
  }

  playVictoryChord() {
    [523.25, 659.25, 783.99, 1046.5].forEach((f, idx) => {
      setTimeout(() => this.tone(f, 0.35, 'triangle', 0.08), idx * 90);
    });
  }

  private tone(freq: number, duration: number, type: OscillatorType, gainPeak: number) {
    const ctx = this.ensureContext();
    if (!ctx) return;
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = type;
    osc.frequency.setValueAtTime(freq, ctx.currentTime);
    gain.gain.setValueAtTime(0.001, ctx.currentTime);
    gain.gain.exponentialRampToValueAtTime(gainPeak, ctx.currentTime + 0.015);
    gain.gain.exponentialRampToValueAtTime(0.0001, ctx.currentTime + duration);
    osc.connect(gain);
    gain.connect(ctx.destination);
    osc.start();
    osc.stop(ctx.currentTime + duration + 0.02);
  }
}

export const soleilAudio = new SoleilAudio();
