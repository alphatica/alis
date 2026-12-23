package com.alphatica.alis.data.gpw.build;

/** Single row of a gpw.pl archive table. Prices and volume are exactly as published. */
record GpwQuoteRow(
		int time,
		String isin,
		String currency,
		double open,
		double high,
		double low,
		double close,
		double changePercent,
		double volume,
		double turnover) {

	public boolean isTraded() {
		return volume > 0 || turnover > 0;
	}

	public GpwQuoteRow withPrices(double newOpen, double newHigh, double newLow, double newClose, double newVolume) {
		return new GpwQuoteRow(time, isin, currency, newOpen, newHigh, newLow, newClose, changePercent, newVolume, turnover);
	}
}
