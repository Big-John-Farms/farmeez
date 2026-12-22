// G1/G2: money is THB everywhere and is always displayed one way, in whole
// baht: ฿1,250. The records keep the satang. The currency code lives in one constant so a
// later currency can replace it without touching call sites.
export const THB = "THB";
export const CURRENCY_CODE = THB;
export const CURRENCY_SYMBOL = "฿";

export function formatMoney(value: number | string | null | undefined): string {
  const parsed = typeof value === "number" ? value : Number(value ?? 0);
  const amount = Number.isFinite(parsed) ? parsed : 0;
  const rounded = Math.round(Math.abs(amount));
  const sign = amount < 0 && rounded > 0 ? "-" : "";
  return `${sign}${CURRENCY_SYMBOL}${rounded.toLocaleString("en-US", { maximumFractionDigits: 0 })}`;
}

/** Short form for chart columns: 950, 28.5k, 1.2M. The full amount is always shown elsewhere. */
export function formatMoneyShort(value: number | string | null | undefined): string {
  const n = Number(value ?? 0);
  const size = Math.abs(n);
  const sign = n < 0 ? "−" : "";
  const cut = (x: number) => x.toFixed(1).replace(/\.0$/, "");
  if (size >= 999_950) return `${sign}${cut(size / 1_000_000)}M`;
  if (size >= 1_000) return `${sign}${cut(size / 1_000)}k`;
  return `${sign}${Math.round(size)}`;
}
