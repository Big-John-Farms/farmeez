// What an animal or crop card says at a glance: where it belongs, how old it is, and what comes next.
import { addDays, parseDay, plannedDates, type PlannedDate } from "./calendar.ts";

export interface CardItem {
  id: string; type: string; name: string; name_th?: string | null; details: Record<string, unknown>;
}

/** Item details flattened; they are nested by type. */
export function flat(details: Record<string, unknown> | null | undefined): Record<string, unknown> {
  const out: Record<string, unknown> = {};
  for (const [k, v] of Object.entries(details ?? {})) {
    if (v && typeof v === "object" && !Array.isArray(v)) Object.assign(out, v);
    else out[k] = v;
  }
  return out;
}

const PICTURE_SECTION: Record<string, string> = {
  cow: "cattle", buffalo: "cattle", pig: "pig", goat: "goat",
  chicken: "poultry", layer: "poultry", broiler: "poultry", duck: "poultry", muscovy: "poultry", quail: "poultry",
  catfish: "fish", tilapia: "fish",
  rice: "rice", corn: "rice", cassava: "rice", sugarcane: "rice",
  mango: "fruit", banana: "fruit", papaya: "fruit", guava: "fruit", longan: "fruit", jackfruit: "fruit", dragon_fruit: "fruit", pineapple: "fruit", watermelon: "fruit",
};
const VEGETABLES = new Set([
  "tomato", "chili", "eggplant", "cucumber", "basil", "sweet_basil", "thai_basil", "okra", "water_spinach", "lettuce", "cabbage",
  "pumpkin", "lemongrass", "long_bean", "taro", "ginger", "garlic", "shallot",
]);
const FLOWERS = /jasmin|marigold|orchid|rose\b|lotus|tagetes|flower|มะลิ|ดาวเรือง|กล้วยไม้|กุหลาบ|ดอก/i;
const FRUIT = /citrus|durian|coconut|cocos|rambutan|mangosteen|lime\b|orange|ทุเรียน|มะพร้าว|เงาะ|มังคุด|มะนาว|ส้ม/i;

/** The order sections are shown in. */
export const SECTIONS = [
  "cattle", "pig", "goat", "poultry", "fish", "otherAnimals",
  "rice", "fruit", "vegetable", "flower", "otherCrops",
  "land", "water", "structure", "equipment", "inventory",
];

/** The section of an item. `picture` is the species picture already worked out for it. */
export function sectionOf(item: CardItem, picture: string): string {
  if (item.type === "plant") {
    if (PICTURE_SECTION[picture]) return PICTURE_SECTION[picture];
    if (VEGETABLES.has(picture)) return "vegetable";
    const words = `${item.name} ${item.name_th ?? ""} ${Object.values(flat(item.details)).filter((v) => typeof v === "string").join(" ")}`;
    return FLOWERS.test(words) ? "flower" : FRUIT.test(words) ? "fruit" : "otherCrops";
  }
  if (item.type === "animal" || item.type === "group") return PICTURE_SECTION[picture] ?? "otherAnimals";
  return item.type;
}

export const dayGap = (from: string, to: string) => Math.round((parseDay(to).getTime() - parseDay(from).getTime()) / 86400000);

/** A stretch of days in the largest unit that reads well. */
export function span(days: number): { n: number; unit: "years" | "months" | "days" } {
  if (days >= 730) return { n: Math.floor(days / 365.25), unit: "years" };
  if (days >= 61) return { n: Math.floor(days / 30.44), unit: "months" };
  return { n: Math.max(0, days), unit: "days" };
}

export interface NextUp<T> { day: string; task?: T; plan?: PlannedDate }

/** The next jobs and planned dates of an item, late ones first. A date is dropped when a job already covers it. */
export function nextUp<T extends { id: string; due_date: string | null; assets?: { id: string }[] }>(
  item: CardItem, tasks: T[], today: string, covers: (task: T, plan: PlannedDate) => boolean = () => false, limit = 3,
): NextUp<T>[] {
  const jobs = tasks
    .filter((t) => t.due_date && (t.assets ?? []).some((a) => a.id === item.id))
    .map((t) => ({ day: t.due_date as string, task: t }));
  // A date that passed long ago was most likely done and never cleared, so it is not a next step.
  const dates = plannedDates([item]).filter((p) => p.day >= addDays(today, -14) && !jobs.some((j) => covers(j.task, p))).map((p) => ({ day: p.day, plan: p }));
  return [...jobs, ...dates].sort((a, b) => a.day.localeCompare(b.day)).slice(0, limit);
}

/** Planned dates that "next" hides because they passed more than 14 days ago, so the card can
 *  say quietly that they were planned and never marked done. A job covering the date hides it. */
export function latePlans<T extends { id: string; due_date: string | null; assets?: { id: string }[] }>(
  item: CardItem, tasks: T[], today: string, covers: (task: T, plan: PlannedDate) => boolean = () => false,
): PlannedDate[] {
  const jobs = tasks.filter((t) => t.due_date && (t.assets ?? []).some((a) => a.id === item.id));
  return plannedDates([item]).filter((p) => p.day < addDays(today, -14) && !jobs.some((j) => covers(j, p)));
}
