let audioContext: AudioContext | null = null;

/** Two-note chime. Silent until the page has had a click or key press, because browsers block sound before that. */
export function playChime(tones: number[] = [659.25, 880]): void {
  try {
    const ctx = (audioContext ??= new AudioContext());
    if (ctx.state === 'suspended') void ctx.resume();
    tones.forEach((frequency, i) => {
      const at = ctx.currentTime + i * 0.16;
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.type = 'sine';
      osc.frequency.setValueAtTime(frequency, at);
      gain.gain.setValueAtTime(0.001, at);
      gain.gain.exponentialRampToValueAtTime(0.16, at + 0.03);
      gain.gain.exponentialRampToValueAtTime(0.001, at + 0.3);
      osc.connect(gain);
      gain.connect(ctx.destination);
      osc.start(at);
      osc.stop(at + 0.32);
    });
  } catch {
    /* sound is optional */
  }
}
