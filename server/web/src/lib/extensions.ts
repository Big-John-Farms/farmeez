import type { ReactNode } from "react";
import type { DtColumn } from "../ui";
import type { Role } from "./api";

/** Menu place: top, farm and business are menu groups; work, places and settings are tabs inside those pages. */
export type NavGroup = "top" | "farm" | "business" | "bottom" | "work" | "places" | "settings";
export type ExtNavItem = { group?: NavGroup; to: string; label: { en: string; th: string }; icon?: string; capability?: string; ownerOnly?: boolean };
export type ExtRoute = { path: string; element: ReactNode; capability?: string; ownerOnly?: boolean };
export type ExtBoardPanel = {
  key: string;
  label: { en: string; th: string };
  capability?: string;
  render: () => ReactNode;
};
export type ExtItemSection = {
  key: string;
  label: { en: string; th: string };
  capability?: string;
  render: (assetId: string) => ReactNode;
};
/** One sale as the Hub sends it. Extensions may add fields of their own. */
export interface Sale {
  id: string; harvest_id: string | null; product_name: string; unit: string;
  customer: string; day: string;
  quantity: string; unit_price: string; total: string;
  cash_category: string; note: string | null; receipt: string | null; receipt_photo_id?: string | null; created_at?: string | null;
}
/** What an extension may add to the sales page. */
export type SalesParts = {
  tiles?: ReactNode;
  columns?: DtColumn<Sale>[];
  actions?: (sale: Sale) => ReactNode;
  detail?: (sale: Sale) => ReactNode;
  cards?: ReactNode;
};
export type ExtModule = {
  navItems?: ExtNavItem[];
  routes?: ExtRoute[];
  boardPanels?: ExtBoardPanel[];
  itemSections?: ExtItemSection[];
  /** Tiles and cards on the Overview page; the extension decides what to show. */
  overviewTiles?: ExtBoardPanel[];
  overviewCards?: ExtBoardPanel[];
  /** A React hook: called on every render of the sales page. */
  useSalesParts?: (page: { sales: Sale[]; reload: () => void }) => SalesParts;
  /** Extra roles offered when a person is added. */
  userRoles?: { role: Role; capability?: string }[];
};

const EXT_MODULES = {} as Record<string, ExtModule>;
export default EXT_MODULES;

const isActive = (x: { capability?: string; ownerOnly?: boolean }, capabilities: string[], owner = false) =>
  (!x.capability || capabilities.includes(x.capability)) && (!x.ownerOnly || owner);

/** Routes the active extensions bring. A route with the same path replaces the core page. */
export function extRoutes(capabilities: string[], owner = false): ExtRoute[] {
  return Object.values(EXT_MODULES).flatMap((m) => m.routes ?? []).filter((r) => isActive(r, capabilities, owner));
}

export function extUserRoles(capabilities: string[]): Role[] {
  return Object.values(EXT_MODULES).flatMap((m) => m.userRoles ?? []).filter((r) => isActive(r, capabilities)).map((r) => r.role);
}
