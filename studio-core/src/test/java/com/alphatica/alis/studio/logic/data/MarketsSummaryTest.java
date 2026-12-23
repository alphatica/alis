package com.alphatica.alis.studio.logic.data;

import com.alphatica.alis.data.gpw.load.GpwLoader;
import com.alphatica.alis.data.market.MarketData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MarketsSummaryTest {

	@TempDir
	Path gpw;

	@Test
	void shouldShowMarketValueAndRatiosOfTheLastSession() throws Exception {
		Files.createDirectories(gpw.resolve("data/stocks"));
		Files.createDirectories(gpw.resolve("data/indicators"));
		Files.createDirectories(gpw.resolve("data/indices"));
		Files.writeString(gpw.resolve("data/stocks/pko.csv"), "time,open,high,low,close,volume\n20261210,110,110,110,110,100\n"
				+ "20261211,107,107,107,107,100\n");
		Files.writeString(gpw.resolve("data/indicators/pko.csv"), "time,mv,pe,pb\n20261210,137500.00,12.5000,2.4000\n"
				+ "20261211,133750.00,,2.3400\n");
		Files.writeString(gpw.resolve("data/indices/wig20.csv"), "time,open,high,low,close,volume\n20261211,2000,2000,2000,2000,0\n");
		MarketData data = GpwLoader.load(gpw).data();

		List<Object[]> rows = MarketsSummary.rows(data);

		assertEquals(List.of("Name", "Type", "First", "Last", "Price", "MV", "PE", "PB"),
				MarketsSummary.COLUMNS.stream().map(column -> column.title()).toList());
		assertEquals(Arrays.asList("pko", "Stock", 20261210, 20261211, 107f, 133750f, null, 2.34f), Arrays.asList(rows.getFirst()));
		assertEquals(Arrays.asList("wig20", "Index", 20261211, 20261211, 2000f, null, null, null), Arrays.asList(rows.getLast()));
	}
}
