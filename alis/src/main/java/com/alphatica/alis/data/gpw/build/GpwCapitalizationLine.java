package com.alphatica.alis.data.gpw.build;

import java.time.YearMonth;

record GpwCapitalizationLine(YearMonth month, String isin, String name, double shares, double marketValue, double priceToEarnings,
				  double priceToBook) {

	static double value(String text) {
		String plain = text.strip().replace(" ", "").replace(" ", "").replace(',', '.');
		if (plain.isEmpty() || "x".equals(plain) || "n.d.".equals(plain) || plain.startsWith("--")) {
			return Double.NaN;
		}
		return Double.parseDouble(plain);
	}

	boolean fits(double close) {
		double expected = shares * close;
		return expected > 0 && Math.abs(marketValue - expected) <= 0.5 + 0.005 * close + 0.002 * expected;
	}
}
