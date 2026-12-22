// Port of the Go ThaiFarmUnitConverter (docs/04 §7): Thai land area.
// 1 rai = 1600 sqm, 1 ngan = 400 sqm, 1 sq wah = 4 sqm.
export const SQM_PER_RAI = 1600;
export const SQM_PER_NGAN = 400;
export const SQM_PER_SQWA = 4;

/** Field area unit codes are "sqm" | "rai" | "ngan" | "sqwa"; unknown codes mean sqm. */
export function areaToSqm(value: number, unit: string): number {
  if (unit === "rai") return value * SQM_PER_RAI;
  if (unit === "ngan") return value * SQM_PER_NGAN;
  if (unit === "sqwa") return value * SQM_PER_SQWA;
  return value;
}

export function sqmToThaiLand(sqm: number): { rai: number; ngan: number; wah: number } {
  const rai = Math.floor(sqm / SQM_PER_RAI);
  const rest = sqm % SQM_PER_RAI;
  const ngan = Math.floor(rest / SQM_PER_NGAN);
  return { rai, ngan, wah: (rest % SQM_PER_NGAN) / SQM_PER_SQWA };
}

/** "50" / "2.5" / "1,600": integers lose the decimal, others keep up to 2 places. */
export function formatNumber(value: number): string {
  const clean = Math.round(value * 100) / 100;
  return clean.toLocaleString("en-US", { maximumFractionDigits: 2 });
}

export function sqmToThaiLandText(sqm: number, lang: "en" | "th" = "th"): string {
  const { rai, ngan, wah } = sqmToThaiLand(sqm);
  return lang === "th"
    ? `${rai} ไร่ ${ngan} งาน ${formatNumber(wah)} ตร.ว.`
    : `${rai} rai ${ngan} ngan ${formatNumber(wah)} sq wah`;
}
