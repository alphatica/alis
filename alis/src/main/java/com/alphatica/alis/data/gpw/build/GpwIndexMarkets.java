package com.alphatica.alis.data.gpw.build;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class GpwIndexMarkets {

	private record Written(GpwDataCatalog catalog, int rows) {
	}

	private GpwIndexMarkets() {
	}

	static long write(Map<String, List<List<GpwIsinSeries>>> markets, GpwCsvWriter writer, GpwDataCatalog catalog) throws IOException {
		List<Written> written = GpwParallel.map(List.copyOf(markets.entrySet()), market -> write(market.getKey(), market.getValue(), writer));
		long rows = 0;
		for (Written market : written) {
			catalog.addAll(market.catalog());
			rows += market.rows();
		}
		return rows;
	}

	private static Written write(String name, List<List<GpwIsinSeries>> chains, GpwCsvWriter writer) throws IOException {
		GpwDataCatalog marketCatalog = new GpwDataCatalog();
		List<GpwQuoteRow> quotes = new ArrayList<>();
		for (int segment = 1; segment <= chains.size(); segment++) {
			GpwIsinSeries isin = chains.get(segment - 1).getFirst();
			marketCatalog.addInstrument("INDEX", name, segment, isin);
			isin.rows().forEach(row -> quotes.add(GpwQuoteNormalizer.fill(GpwStockSegments.quote(row))));
		}
		writer.write(name, quotes);
		return new Written(marketCatalog, quotes.size());
	}
}
