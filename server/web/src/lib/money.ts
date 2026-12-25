// G1/G2: money is THB everywhere and is always displayed one way, in whole
// baht: ฿1,250. The records keep the satang. The currency code lives in one constant so a
// later currency can replace it without touching call sites.
export const THB = "THB";
export const CURRENCY_CODE = THB;
export const CURRENCY_SYMBOL = "฿";
/** Nothing to show yet, or it could not be read: never a made-up zero. */
export const UNKNOWN_MONEY = "–";

/** A real amount, or null when the value is missing or not a number. */
function amountOf(value: number | string | null | undefined): number | null {
  if (value === null || value === undefined) return null;
  if (typeof value === "string" && value.trim() === "") return null;
  const n = typeof value === "number" ? value : Number(value);
  return Number.isFinite(n) ? n : null;
}

export function formatMoney(value: number | string | null | undefined): string {
  const amount = amountOf(value);
  if (amount === null) return UNKNOWN_MONEY;
  const rounded = Math.round(Math.abs(amount));
  const sign = amount < 0 && rounded > 0 ? "-" : "";
  return `${sign}${CURRENCY_SYMBOL}${rounded.toLocaleString("en-US", { maximumFractionDigits: 0 })}`;
}

/** Short form for chart columns: 950, 28.5k, 1.2M. The full amount is always shown elsewhere. */
export function formatMoneyShort(value: number | string | null | undefined): string {
  const n = amountOf(value);
  if (n === null) return UNKNOWN_MONEY;
  const size = Math.abs(n);
  const sign = n < 0 ? "−" : "";
  const cut = (x: number) => x.toFixed(1).replace(/\.0$/, "");
  if (size >= 999_950) return `${sign}${cut(size / 1_000_000)}M`;
  if (size >= 1_000) return `${sign}${cut(size / 1_000)}k`;
  return `${sign}${Math.round(size)}`;
}
