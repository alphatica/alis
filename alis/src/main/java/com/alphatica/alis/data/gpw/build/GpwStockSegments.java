package com.alphatica.alis.data.gpw.build;

import com.alphatica.alis.data.gpw.download.GpwRawRow;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;

final class GpwStockSegments {

	private final GpwDataCatalog catalog;
	private final GpwFundamentals fundamentals;
	private final Map<String, GpwIsinSeries> raw;
	private final NavigableSet<Integer> sessions;

	GpwStockSegments(GpwDataCatalog catalog, GpwFundamentals fundamentals, List<GpwIsinSeries> stocks, NavigableSet<Integer> sessions) {
		this.catalog = catalog;
		this.fundamentals = fundamentals;
		this.sessions = sessions;
		this.raw = new HashMap<>();
		stocks.forEach(isin -> raw.put(isin.isin(), isin));
	}

	long[] write(Map<String, List<List<GpwIsinSeries>>> markets, Path stocks, Path indicatorsDirectory) throws IOException {
		GpwCsvWriter writer = new GpwCsvWriter(stocks);
		GpwCsvWriter indicatorsWriter = new GpwCsvWriter(indicatorsDirectory);
		List<Market> written = GpwParallel.map(List.copyOf(markets.entrySet()),
				market -> write(market.getKey(), market.getValue(), writer, indicatorsWriter));
		long[] counts = new long[2];
		for (Market market : written) {
			catalog.addAll(market.catalog());
			counts[0] += market.quotes();
			counts[1] += market.indicators();
		}
		return counts;
	}

	record Segment(List<GpwQuoteRow> quotes, List<GpwIndicatorRow> indicators) {
	}

	private record Market(GpwDataCatalog catalog, long quotes, long indicators) {
	}

	private Market write(String name, List<List<GpwIsinSeries>> chains, GpwCsvWriter writer, GpwCsvWriter indicatorsWriter)
			throws IOException {
		GpwDataCatalog marketCatalog = new GpwDataCatalog();
		List<GpwQuoteRow> quotes = new ArrayList<>();
		List<GpwIndicatorRow> indicators = new ArrayList<>();
		for (int segment = 1; segment <= chains.size(); segment++) {
			Segment built = build(marketCatalog, name, segment, chains.get(segment - 1));
			quotes.addAll(built.quotes());
			indicators.addAll(built.indicators());
		}
		writer.write(name, quotes);
		if (!indicators.isEmpty()) {
			indicatorsWriter.writeIndicators(name, indicators);
		}
		return new Market(marketCatalog, quotes.size(), indicators.size());
	}

	private Segment build(GpwDataCatalog target, String name, int segment, List<GpwIsinSeries> chain) {
		List<GpwQuoteRow> quotes = new ArrayList<>();
		for (GpwIsinSeries isin : chain) {
			target.addInstrument("STOCK", name, segment, isin);
			isin.rows().forEach(row -> quotes.add(GpwQuoteNormalizer.fill(quote(row))));
		}
		GpwAdjustedSeries adjusted = new GpwPriceAdjuster(quotes, sessions).adjust();
		adjusted.report().pending().forEach(pending -> target.addPending(name, pending));
		List<GpwDailyIndicators.Split> splits = GpwEventType.classify(adjusted.report().events(), fundamentals,
				(event, type) -> target.addAdjustment(name, segment, event, type));
		List<GpwQuoteRow> traded = adjusted.rows().stream().filter(GpwQuoteRow::isTraded).toList();
		return new Segment(traded, GpwDailyIndicators.of(traded, raw, fundamentals, splits));
	}

	static GpwQuoteRow quote(GpwRawRow row) {
		return new GpwQuoteRow(row.time(), row.isin(), row.currency(), row.open(), row.high(), row.low(), row.close(),
				row.changePercent(), row.volume(), row.turnover());
	}
}
