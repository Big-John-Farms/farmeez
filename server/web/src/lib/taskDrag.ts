// Drag a job to another day or time, with a mouse or a finger. A place that takes a job has
// data-drop-day="2026-12-24" and, when it means a time, data-drop-time="08:00" ("" = any time).
import { useEffect, useRef, useState, type PointerEvent as ReactPointerEvent } from "react";

const HOLD_MS = 280; // a finger holds first, so the page can still be scrolled

export function useTaskDrag<T>(onDrop: (item: T, day: string, time?: string | null) => void) {
  const [item, setItem] = useState<T | null>(null);
  const drop = useRef(onDrop);
  drop.current = onDrop;
  const stop = useRef<(() => void) | null>(null);
  useEffect(() => () => stop.current?.(), []);

  const start = (value: T, label: string, down: ReactPointerEvent<HTMLElement>) => {
    if (down.button !== 0 || !down.isPrimary) return;
    stop.current?.();
    const touch = down.pointerType !== "mouse";
    let x = down.clientX, y = down.clientY;
    const x0 = x, y0 = y;
    let ghost: HTMLElement | null = null;
    let over: Element | null = null;
    let hold = 0, scroll = 0;

    const target = () => document.elementFromPoint(x, y)?.closest("[data-drop-day]") ?? null;
    const place = () => {
      if (!ghost) return;
      ghost.style.transform = `translate(${x + 12}px, ${y + 12}px)`;
      const next = target();
      if (next !== over) { over?.classList.remove("drop-here"); next?.classList.add("drop-here"); over = next; }
    };
    const begin = () => {
      ghost = document.createElement("div");
      ghost.className = "drag-ghost";
      ghost.textContent = label;
      document.body.appendChild(ghost);
      document.body.classList.add("dragging");
      setItem(value);
      if (touch) navigator.vibrate?.(30);
      scroll = window.setInterval(() => {
        const step = y < 70 ? -14 : y > window.innerHeight - 70 ? 14 : 0;
        if (step) { window.scrollBy(0, step); place(); }
      }, 16);
      place();
    };
    const end = () => {
      window.clearTimeout(hold);
      window.clearInterval(scroll);
      over?.classList.remove("drop-here");
      ghost?.remove();
      document.body.classList.remove("dragging");
      window.removeEventListener("pointermove", move);
      window.removeEventListener("pointerup", up);
      window.removeEventListener("pointercancel", end);
      window.removeEventListener("keydown", key);
      window.removeEventListener("touchmove", still);
      window.removeEventListener("contextmenu", noMenu);
      stop.current = null;
      setItem(null);
    };
    const move = (e: PointerEvent) => {
      if (e.pointerId !== down.pointerId) return;
      x = e.clientX; y = e.clientY;
      if (!ghost) {
        if (Math.hypot(x - x0, y - y0) < 7) return;
        if (touch) return end(); // moved before the hold: this is scrolling
        begin();
      }
      place();
    };
    const up = (e: PointerEvent) => {
      if (e.pointerId !== down.pointerId) return;
      const at = ghost ? target() : null;
      if (ghost) {
        // The click that follows a drag must not open the job.
        const swallow = (c: MouseEvent) => { c.stopPropagation(); c.preventDefault(); };
        window.addEventListener("click", swallow, { capture: true, once: true });
        window.setTimeout(() => window.removeEventListener("click", swallow, { capture: true }), 50);
      }
      const day = at?.getAttribute("data-drop-day");
      const time = at?.getAttribute("data-drop-time");
      end();
      if (day) drop.current(value, day, time == null ? undefined : time === "" ? null : time);
    };
    const key = (e: KeyboardEvent) => { if (e.key === "Escape") end(); };
    const still = (e: TouchEvent) => { if (ghost) e.preventDefault(); };
    const noMenu = (e: Event) => { if (touch) e.preventDefault(); };

    if (touch) hold = window.setTimeout(begin, HOLD_MS);
    window.addEventListener("pointermove", move);
    window.addEventListener("pointerup", up);
    window.addEventListener("pointercancel", end);
    window.addEventListener("keydown", key);
    window.addEventListener("touchmove", still, { passive: false });
    window.addEventListener("contextmenu", noMenu);
    stop.current = end;
  };

  return {
    /** The job being dragged, or null. */
    item,
    grab: (value: T, label: string) => ({
      "data-grab": "",
      onPointerDown: (e: ReactPointerEvent<HTMLElement>) => start(value, label, e),
      onDragStart: (e: { preventDefault: () => void }) => e.preventDefault(),
    }),
  };
}
