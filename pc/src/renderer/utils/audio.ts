// Pure local Web Audio API chime synthesis — zero network calls or external assets

export function playAlertChime(urgent: boolean): void {
  try {
    const AudioCtx = window.AudioContext || (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
    if (!AudioCtx) return;
    const ctx = new AudioCtx();

    const notes = urgent ? [880, 1174.66, 880, 1174.66] : [587.33, 880];
    const step = urgent ? 0.13 : 0.14;

    notes.forEach((freq, idx) => {
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.type = urgent ? 'triangle' : 'sine';
      osc.frequency.value = freq;

      const start = ctx.currentTime + idx * step;
      gain.gain.setValueAtTime(0.001, start);
      gain.gain.exponentialRampToValueAtTime(urgent ? 0.22 : 0.14, start + 0.02);
      gain.gain.exponentialRampToValueAtTime(0.001, start + step * 0.9);

      osc.connect(gain);
      gain.connect(ctx.destination);
      osc.start(start);
      osc.stop(start + step);
    });
  } catch {
    // Ignore audio context restrictions
  }
}
