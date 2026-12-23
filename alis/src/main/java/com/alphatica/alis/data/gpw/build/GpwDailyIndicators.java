package com.alphatica.alis.data.gpw.build;

import com.alphatica.alis.data.gpw.download.GpwRawRow;
import com.alphatica.alis.data.time.Time;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

final class GpwDailyIndicators {

	private static final long MAX_SOURCE_AGE_DAYS = 65;

	private GpwDailyIndicators() {
	}

	record Split(String isin, int time, double factor) {
	}

	static List<GpwIndicatorRow> of(List<GpwQuoteRow> quotes, Map<String, GpwIsinSeries> raw, GpwFundamentals fundamentals,
									List<Split> splits) {
		List<GpwIndicatorRow> rows = new ArrayList<>();
		for (GpwQuoteRow quote : quotes) {
			Optional<GpwFundamental> source = fundamentals.at(quote.isin(), quote.time());
			GpwIsinSeries series = raw.get(quote.isin());
			GpwRawRow rawRow = series == null ? null : series.rowAt(quote.time());
			if (source.isEmpty() || rawRow == null || isTooOld(source.get().asOf(), quote.time())) {
				continue;
			}
			GpwIndicatorRow row = row(quote.time(), rawRow.close(), source.get(), splitFactor(splits, quote.isin(), source.get().asOf(),
					quote.time()));
			if (!Double.isNaN(row.marketValue()) || !Double.isNaN(row.priceToEarnings()) || !Double.isNaN(row.priceToBook())) {
				rows.add(row);
			}
		}
		return rows;
	}

	private static boolean isTooOld(int asOf, int time) {
		return new Time(time).epochDay() - new Time(asOf).epochDay() > MAX_SOURCE_AGE_DAYS;
	}

	private static GpwIndicatorRow row(int time, double close, GpwFundamental source, double splitFactor) {
		double marketValue = close * source.shares() / splitFactor;
		double scale = source.marketValue() > 0 ? marketValue / source.marketValue() : Double.NaN;
		return new GpwIndicatorRow(time, marketValue, source.priceToEarnings() * scale, source.priceToBook() * scale);
	}

	private static double splitFactor(List<Split> splits, String isin, int asOf, int time) {
		double factor = 1;
		for (Split split : splits) {
			if (split.isin().equals(isin) && split.time() > asOf && split.time() <= time) {
				factor *= split.factor();
			}
		}
		return factor;
	}
}
