// Pest and disease cards: what it is, how to see it, what to do first, when to get help.
// The cards are data (web/src/data/pests.json); this module only types and picks them.
export type PestKind = "insect" | "disease" | "other";

export interface PestSource {
  title: string;
  url: string;
  /** The day the source page was really opened, YYYY-MM-DD. */
  read_on: string;
}

export interface PestCard {
  key: string;
  /** Crop species keys as in api/app/data/species_care.json. */
  crops: string[];
  kind: PestKind;
  name_en: string;
  name_th: string;
  look_en: string;
  look_th: string;
  check_en: string;
  check_th: string;
  first_steps_en: string;
  first_steps_th: string;
  ask_help_en: string;
  ask_help_th: string;
  /** Months 1-12 when it is common, or null for all year. */
  season: number[] | null;
  sources: PestSource[];
  review: "draft";
}

export const KIND_WORDS: PestKind[] = ["insect", "disease", "other"];

export function isKnownKind(kind: string): kind is PestKind {
  return (KIND_WORDS as string[]).includes(kind);
}

/** In season now? A card with no season is all year. */
export function inSeason(card: PestCard, month: number): boolean {
  return card.season == null || card.season.includes(month);
}

/** The cards of a crop, the ones in season now first, then by name. Unknown crop: none. */
export function cardsForCrop(cards: PestCard[], cropKey: string, month: number): PestCard[] {
  if (!cropKey) return [];
  return cards
    .filter((c) => c.crops.includes(cropKey))
    .sort(
      (a, b) =>
        Number(inSeason(b, month)) - Number(inSeason(a, month)) ||
        a.name_en.localeCompare(b.name_en),
    );
}
