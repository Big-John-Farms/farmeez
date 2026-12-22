// One standard set of work symbols: a work type maps to a symbol, a color and a word.
// Used wherever work is listed (calendar, work list, overview, history, search) so one shape always means one kind of work.
// Shapes differ (color never carries the meaning alone) and every symbol is shown next to its word in the legend.
import type { CSSProperties, ReactNode } from "react";
import { Axe, Baby, Banknote, Droplets, Eye, FlaskConical, ListChecks, Scissors, Skull, Sprout, Syringe, Wheat, Wrench, ArrowRightLeft, type LucideIcon } from "lucide-react";
import { useT, type Strings } from "../lib/i18n";

export type WorkKind =
  | "feeding" | "planting" | "watering" | "fertilizer" | "treatment" | "pruning" | "harvest" | "birth"
  | "death" | "butchering" | "sale" | "maintenance" | "movement" | "check" | "general";

/** Order of the legend. */
export const WORK_KINDS: WorkKind[] = [
  "feeding", "planting", "watering", "fertilizer", "treatment", "pruning", "harvest", "birth",
  "death", "butchering", "sale", "maintenance", "movement", "check", "general",
];

/** Cow face: Lucide has no farm animal, so this one is drawn (24 grid, same stroke as the Lucide set). */
function Cow({ size = 18 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth={2} strokeLinecap="round" strokeLinejoin="round" aria-hidden focusable="false">
      <path d="M7.5 8h9c1.4 0 2.5 1.1 2.5 2.5v4.5a5 5 0 0 1-5 5h-4a5 5 0 0 1-5-5v-4.5C5 9.1 6.1 8 7.5 8z" />
      <path d="M7 8 4.5 3.5M17 8l2.5-4.5M5 11H2.5M19 11h2.5" />
      <path d="M9.5 17h5" />
      <circle cx="9.5" cy="12.5" r="0.8" fill="currentColor" />
      <circle cx="14.5" cy="12.5" r="0.8" fill="currentColor" />
    </svg>
  );
}

type Def = { icon: LucideIcon | typeof Cow; color: string };
// Colors come from the theme tokens only.
const DEFS: Record<WorkKind, Def> = {
  feeding: { icon: Cow, color: "var(--accent)" },
  planting: { icon: Sprout, color: "var(--status-ok)" },
  watering: { icon: Droplets, color: "var(--status-water)" },
  fertilizer: { icon: FlaskConical, color: "var(--status-big)" },
  treatment: { icon: Syringe, color: "var(--status-overdue)" },
  pruning: { icon: Scissors, color: "var(--status-ok)" },
  harvest: { icon: Wheat, color: "var(--status-warn)" },
  birth: { icon: Baby, color: "var(--status-big)" },
  death: { icon: Skull, color: "var(--muted)" },
  butchering: { icon: Axe, color: "var(--status-overdue)" },
  sale: { icon: Banknote, color: "var(--primary)" },
  maintenance: { icon: Wrench, color: "var(--muted)" },
  movement: { icon: ArrowRightLeft, color: "var(--status-water)" },
  check: { icon: Eye, color: "var(--ink)" },
  general: { icon: ListChecks, color: "var(--muted)" },
};

/** Solid color of each kind of work, for filled calendar squares. White on each reads at 4.5:1 or better, in every theme. */
export const WORK_FILL: Record<WorkKind, string> = {
  feeding: "#B8420A", planting: "#15803D", watering: "#0369A1", fertilizer: "#6D28D9", treatment: "#BE123C", pruning: "#4D7C0F", harvest: "#8A5A00", birth: "#C0226B",
  death: "#475569", butchering: "#7F1D1D", sale: "#065F46", maintenance: "#4B5563", movement: "#0E7490", check: "#1D4ED8", general: "#5B5246",
};

const TYPE_KIND: Record<string, WorkKind> = {
  feeding: "feeding", input: "fertilizer", treatment: "treatment", harvest: "harvest", birth: "birth", death: "death",
  slaughter: "butchering", sale: "sale", maintenance: "maintenance", movement: "movement", observation: "check", activity: "general",
};

// Words that say what an "activity" or "input" really is: subtype first, then the title (English and Thai).
const WORDS: [WorkKind, RegExp][] = [
  ["butchering", /butcher|slaughter|ชำแหละ|เชือด|ฆ่า/i],
  ["pruning", /prun|trim|ตัดแต่ง|ตัดกิ่ง/i],
  ["planting", /plant|sow|seed|transplant|ปลูก|หว่าน|เพาะ|ย้ายกล้า|กล้า/i],
  ["watering", /water|irrigat|sprinkl|รดน้ำ|ให้น้ำ|ชลประทาน|สปริงเกอร์/i],
  ["fertilizer", /fertili[sz]|manure|compost|ปุ๋ย/i],
  ["feeding", /\bfeed|อาหาร/i],
  ["harvest", /harvest|เก็บเกี่ยว/i],
];

export function workKind(w: { type: string; subtype?: string | null; title?: string | null }): WorkKind {
  const base = TYPE_KIND[w.type] ?? "general";
  if (w.type !== "activity" && w.type !== "input") return base;
  for (const text of [w.subtype, w.title]) {
    if (!text) continue;
    for (const [kind, re] of WORDS) if (re.test(text)) return kind;
  }
  return base;
}

/** The bare icon, for places that bring their own background. */
export function WorkIcon({ kind, size }: { kind: WorkKind; size: number }) {
  const C = DEFS[kind].icon;
  return <C size={size} aria-hidden />;
}

export const workWord = (s: Strings, kind: WorkKind): string => s.workKinds[kind];

/** The small symbol. `dashed` marks a planned date (not a job). */
export function WorkSymbol({ kind, size = 18, dashed = false, title }: { kind: WorkKind; size?: number; dashed?: boolean; title?: string }) {
  const d = DEFS[kind];
  const C = d.icon;
  return (
    <span className={`wsym${dashed ? " planned" : ""}`} style={{ "--wc": d.color, "--ws": `${size}px` } as CSSProperties} title={title}>
      <C size={size} {...(C === Cow ? {} : { strokeWidth: 2.2, "aria-hidden": true, focusable: false })} />
    </span>
  );
}

/** Symbol + the word, for places where there is room. */
export function WorkTag({ kind, children }: { kind: WorkKind; children?: ReactNode }) {
  const { s } = useT();
  return (
    <span className="wtag">
      <WorkSymbol kind={kind} />
      <span>{children ?? workWord(s, kind)}</span>
    </span>
  );
}

/** "What the symbols mean". */
export function WorkLegend() {
  const { s } = useT();
  return (
    <details className="wlegend">
      <summary>{s.symbolsMeaning}</summary>
      <ul>
        {WORK_KINDS.map((k) => (
          <li key={k}>
            <WorkSymbol kind={k} size={24} />
            <span>{workWord(s, k)}</span>
          </li>
        ))}
        <li>
          <WorkSymbol kind="general" size={24} dashed />
          <span>{s.symbolPlanned}</span>
        </li>
      </ul>
    </details>
  );
}
