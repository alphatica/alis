package com.alphatica.alis.data.gpw.build;


import com.alphatica.alis.data.gpw.download.GpwRawFiles;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.alphatica.alis.data.gpw.build.GpwFundamentalsTest.series;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpwDailyIndicatorsTest {

	private static final String ISIN = "PLPKO0000016";

	@TempDir
	Path raw;

	@Test
	void shouldGiveTableValuesOnTheLastSessionOfTheMonth() throws IOException {
		GpwIsinSeries pko = series(ISIN, "PKOBP", 20180130, 44.0, 20180131, 45.66, 20180201, 50.0);
		kap("201801", "1;" + ISIN + ";PKOBP;1250;57075;13756.99;8.22;35352;19.8;1.61;---");

		List<GpwIndicatorRow> rows = indicators(pko, List.of());

		assertEquals(2, rows.size());
		assertEquals(20180131, rows.getFirst().time());
		assertEquals(57075, rows.getFirst().marketValue(), 1e-6);
		assertEquals(19.8, rows.getFirst().priceToEarnings(), 1e-9);
		assertEquals(1.61, rows.getFirst().priceToBook(), 1e-9);
	}

	@Test
	void shouldScaleRatiosWithMarketValueOfTheDay() throws IOException {
		GpwIsinSeries pko = series(ISIN, "PKOBP", 20180131, 45.66, 20180201, 50.0);
		kap("201801", "1;" + ISIN + ";PKOBP;1250;57075;13756.99;8.22;35352;19.8;1.61;---");

		GpwIndicatorRow row = indicators(pko, List.of()).getLast();

		assertEquals(62500, row.marketValue(), 1e-6);
		assertEquals(19.8 * 62500 / 57075, row.priceToEarnings(), 1e-9);
		assertEquals(1.61 * 62500 / 57075, row.priceToBook(), 1e-9);
	}

	@Test
	void shouldMultiplySharesBySplitsAfterTheTable() throws IOException {
		GpwIsinSeries pko = series(ISIN, "PKOBP", 20180131, 50.0, 20180205, 50.0, 20180206, 5.0);
		kap("201801", "1;" + ISIN + ";PKOBP;100;5000;1000;1;2500;10;2;---");

		List<GpwIndicatorRow> rows = indicators(pko, List.of(new GpwDailyIndicators.Split(ISIN, 20180206, 0.1)));

		assertEquals(5000, rows.get(1).marketValue(), 1e-6);
		assertEquals(5000, rows.get(2).marketValue(), 1e-6);
		assertEquals(10, rows.get(2).priceToEarnings(), 1e-9);
	}

	@Test
	void shouldLeaveRatioMissingWhenTableHasNone() throws IOException {
		GpwIsinSeries azoty = series(ISIN, "GRUPAAZOTY", 20261130, 13.74);
		kap("202611", "73;" + ISIN + ";GRUPAAZOTY;99.195484;1362.95;304.69;0.09;-462.75;x;x;---");

		GpwIndicatorRow row = indicators(azoty, List.of()).getFirst();

		assertEquals(1362.95, row.marketValue(), 0.01);
		assertTrue(Double.isNaN(row.priceToEarnings()));
		assertTrue(Double.isNaN(row.priceToBook()));
	}

	@Test
	void shouldSkipDaysMoreThan65DaysAfterTheTable() throws IOException {
		GpwIsinSeries pko = series(ISIN, "PKOBP", 20180131, 45.66, 20180406, 46.0, 20180407, 47.0);
		kap("201801", "1;" + ISIN + ";PKOBP;1250;57075;13756.99;8.22;35352;19.8;1.61;---");

		List<GpwIndicatorRow> rows = indicators(pko, List.of());

		assertEquals(List.of(20180131, 20180406), rows.stream().map(GpwIndicatorRow::time).toList());
	}

	@Test
	void shouldSkipDaysBeforeTheFirstTable() throws IOException {
		GpwIsinSeries pko = series(ISIN, "PKOBP", 20180130, 44.0);
		kap("201802", "1;" + ISIN + ";PKOBP;1250;57075;13756.99;8.22;35352;19.8;1.61;---");

		assertTrue(indicators(pko, List.of()).isEmpty());
	}

	private List<GpwIndicatorRow> indicators(GpwIsinSeries series, List<GpwDailyIndicators.Split> splits) throws IOException {
		GpwFundamentals fundamentals = GpwFundamentals.read(raw, List.of(series), new ArrayList<>());
		List<GpwQuoteRow> quotes = series.rows().stream().map(GpwStockSegments::quote).toList();
		return GpwDailyIndicators.of(quotes, Map.of(series.isin(), series), fundamentals, splits);
	}

	private void kap(String month, String row) throws IOException {
		Files.createDirectories(raw.resolve("kap"));
		Files.writeString(raw.resolve("kap/" + month + ".csv"), GpwRawFiles.KAP_HEADER + "\n" + row + "\n");
	}
}
