package com.alphatica.alis.data.gpw.build;


/**
 * Fills in what gpw.pl leaves out.
 * <p>
 * Before continuous trading was introduced there was a single fixing per session, so open,
 * high and low are published as zero - the close is then the only price of the day. Volume is
 * missing for some sessions as well and is recovered from the published turnover.
 */
final class GpwQuoteNormalizer {

	private static final double THOUSAND = 1000.0;

	private GpwQuoteNormalizer() {
	}

	static GpwQuoteRow fill(GpwQuoteRow row) {
		double close = row.close();
		return row.withPrices(
				price(row.open(), close),
				price(row.high(), close),
				price(row.low(), close),
				close,
				volume(row, close));
	}

	private static double price(double value, double close) {
		return value > 0 ? value : close;
	}

	private static double volume(GpwQuoteRow row, double close) {
		if (row.volume() > 0 || row.turnover() <= 0 || close <= 0) {
			return row.volume();
		}
		return Math.round(row.turnover() * THOUSAND / close);
	}
}
