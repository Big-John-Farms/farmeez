// A two-tone siren made by the browser itself: no sound file, works without internet.
import { useEffect, useState } from "react";

let ctx: AudioContext | null = null;
function audio(): AudioContext | null {
  try {
    ctx ??= new AudioContext();
  } catch { /* no sound on this device */ }
  return ctx;
}
// Browsers allow sound only after the person touched the page once: unlock on the first touch.
export async function unlockSound() {
  try { await audio()?.resume(); } catch { /* still blocked */ }
}
if (typeof document !== "undefined") {
  for (const ev of ["pointerdown", "keydown"]) document.addEventListener(ev, () => void unlockSound(), { once: true });
}

function beep(c: AudioContext) {
  [880, 620, 880, 620].forEach((hz, i) => {
    const at = c.currentTime + i * 0.22;
    const tone = c.createOscillator(), volume = c.createGain();
    tone.type = "square";
    tone.frequency.value = hz;
    volume.gain.setValueAtTime(0.35, at);
    volume.gain.exponentialRampToValueAtTime(0.001, at + 0.21);
    tone.connect(volume).connect(c.destination);
    tone.start(at);
    tone.stop(at + 0.22);
  });
}

/** Sounds every 2 seconds while on. Returns true when the browser is blocking the sound. */
export function useAlarmSound(on: boolean): boolean {
  const [blocked, setBlocked] = useState(false);
  useEffect(() => {
    if (!on) return;
    const ring = () => {
      const c = audio();
      void c?.resume().catch(() => {});
      if (c?.state === "running") beep(c);
      setBlocked(c?.state !== "running");
      navigator.vibrate?.([400, 150, 400]);
    };
    ring();
    const timer = window.setInterval(ring, 2000);
    return () => window.clearInterval(timer);
  }, [on]);
  return on && blocked;
}
