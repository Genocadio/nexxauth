/**
 * Money and rates as the API sends them: amounts in the currency's smallest
 * unit, rates in basis points (250 = 2.5 %).
 */

function fractionDigits(currency: string): number {
  try {
    return new Intl.NumberFormat("en", { style: "currency", currency }).resolvedOptions().maximumFractionDigits ?? 2;
  } catch {
    return 2;
  }
}

/** 150000, "RWF" → "150,000 RWF"; 1550, "EUR" → "15.50 EUR". */
export function formatMinor(amountMinor: number, currency: string): string {
  const digits = fractionDigits(currency);
  const value = amountMinor / 10 ** digits;
  return `${value.toLocaleString(undefined, { minimumFractionDigits: digits, maximumFractionDigits: digits })} ${currency}`;
}

/** 250 → "2.5%". */
export function formatRate(bps: number): string {
  return `${(bps / 100).toLocaleString(undefined, { maximumFractionDigits: 2 })}%`;
}

/** "2.5" → 250; null when it is not a percentage between 0 and 100 with at most two decimals. */
export function percentToBps(percent: string): number | null {
  const text = percent.trim().replace(",", ".").replace(/%$/, "");
  if (!/^\d{1,3}(\.\d{1,2})?$/.test(text)) return null;
  const bps = Math.round(Number(text) * 100);
  return bps <= 10_000 ? bps : null;
}
