// TV board helpers: screen order, crop rows and paging. Kept out of the page so
// the behavior can be tested without a browser.

export type BoardScreenId = "farm" | "power" | "animals" | "cameras" | "map" | "work" | "crops";

export const BOARD_SCREEN_IDS: BoardScreenId[] = ["farm", "power", "animals", "cameras", "map", "work", "crops"];

/** Screens offered and shown by default. The map is available but not on until chosen. */
export const DEFAULT_BOARD_SCREENS: BoardScreenId[] = ["farm", "power", "animals", "cameras", "work", "crops"];

/** The screens a person chose in Settings, in their order, minus unknown ids and empty screens. */
export function orderedBoardScreens(
  chosen: readonly string[],
  hasData: (id: BoardScreenId) => boolean = () => true,
): BoardScreenId[] {
  return chosen
    .filter((id): id is BoardScreenId => (BOARD_SCREEN_IDS as string[]).includes(id))
    .filter(hasData);
}

/**
 * Rows for the crops screen: plants only (an animal with a harvest date is not
 * a crop), each plant once (a harvest row wins over its card).
 */
export function cropRows<
  H extends { id: string; type: string },
  C extends { id: string; type: string },
>(harvest: H[], cards: C[]): (H | C)[] {
  const harvestPlants = harvest.filter((h) => h.type === "plant");
  const seen = new Set(harvestPlants.map((h) => h.id));
  return [...harvestPlants, ...cards.filter((c) => c.type === "plant" && !seen.has(c.id))];
}

/** Pages needed for rows, at least one so a page index is always valid. */
export function pageCount(total: number, size: number): number {
  return Math.max(1, Math.ceil(total / size));
}

/** One page of rows; an out-of-range page returns empty instead of wrapping. */
export function pageSlice<T>(rows: T[], page: number, size: number): T[] {
  const start = Math.max(0, page) * size;
  return rows.slice(start, start + size);
}
