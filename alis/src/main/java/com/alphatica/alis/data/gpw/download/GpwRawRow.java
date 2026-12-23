package com.alphatica.alis.data.gpw.download;

public record GpwRawRow(
		String name,
		int time,
		String isin,
		String currency,
		double open,
		double high,
		double low,
		double close,
		double changePercent,
		double volume,
		double trades,
		double turnover) {

	public GpwRawRow withName(String newName) {
		return new GpwRawRow(newName, time, isin, currency, open, high, low, close, changePercent, volume, trades, turnover);
	}
}
