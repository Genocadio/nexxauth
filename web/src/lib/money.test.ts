import { describe, expect, it } from "vitest";
import { formatMinor, formatRate, percentToBps } from "@/lib/money";

describe("money", () => {
  it("formats amounts in the currency's own unit", () => {
    expect(formatMinor(150000, "RWF")).toBe(`${(150000).toLocaleString()} RWF`);
    expect(formatMinor(1550, "EUR")).toBe(`${(15.5).toLocaleString(undefined, { minimumFractionDigits: 2 })} EUR`);
  });

  it("turns rates into percentages and back", () => {
    expect(formatRate(250)).toBe(`${(2.5).toLocaleString()}%`);
    expect(percentToBps("2.5")).toBe(250);
    expect(percentToBps("3%")).toBe(300);
    expect(percentToBps("2,75")).toBe(275);
    expect(percentToBps("101")).toBeNull();
    expect(percentToBps("2.555")).toBeNull();
    expect(percentToBps("abc")).toBeNull();
  });
});
