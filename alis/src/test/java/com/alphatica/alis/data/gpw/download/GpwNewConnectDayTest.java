package com.alphatica.alis.data.gpw.download;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static com.alphatica.alis.data.gpw.download.GpwNewConnectTestFiles.INDICATORS_HEADER;
import static com.alphatica.alis.data.gpw.download.GpwNewConnectTestFiles.MODERN_HEADER;
import static com.alphatica.alis.data.gpw.download.GpwNewConnectTestFiles.OLD_HEADER;
import static com.alphatica.alis.data.gpw.download.GpwNewConnectTestFiles.cells;
import static com.alphatica.alis.data.gpw.download.GpwNewConnectTestFiles.indicatorRow;
import static com.alphatica.alis.data.gpw.download.GpwNewConnectTestFiles.modernRow;
import static com.alphatica.alis.data.gpw.download.GpwNewConnectTestFiles.workbook;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpwNewConnectDayTest {

	private static final LocalDate SESSION = LocalDate.of(2020, 4, 14);

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void shouldReadModernLayoutInRawFormat(boolean xlsx) throws IOException {
		List<List<Object>> stocks = new ArrayList<>(MODERN_HEADER);
		stocks.add(modernRow("PLCRPJR00019", "CREEPYJAR", 385.0, 4.62, 425.0, 340.0, 449.0, 1245.0, 24155.0, 9100181.0));
		stocks.add(modernRow("PLESLTN00010", "4MOBILITY", 1.06, 0.0, "---", "---", "---", 0.0, 0.0, 0.0));
		stocks.add(cells("", "", "", "", "", "", "", "", "Razem"));
		List<List<Object>> indicators = new ArrayList<>(INDICATORS_HEADER);
		indicators.add(indicatorRow("PLCRPJR00019", "CREEPYJAR", 679436.0, 261.58, 7.46, "2019-12-31", "J", 35.06, "x", "---"));

		GpwNewConnectDay.Day day = GpwNewConnectDay.parse(workbook(xlsx, stocks, indicators), SESSION);

		assertEquals(2, day.quotes().size());
		assertEquals("CREEPYJAR", day.quotes().getFirst().name());
		assertEquals(List.of("14-04-2020", "PLCRPJR00019", "PLN", "425,0000", "449,0000", "340,0000", "385,0000", "4,62", "24 155",
				"1 245", "9 100,18"), day.quotes().getFirst().cells());
		assertEquals(List.of("14-04-2020", "PLESLTN00010", "PLN", "0,0000", "0,0000", "0,0000", "1,0600", "0,00", "0", "0", "0,00"),
				day.quotes().get(1).cells());
		assertEquals(List.of(List.of("1", "PLCRPJR00019", "CREEPYJAR", "650", "679 436", "261,58", "7,46", "2019-12-31", "J",
				"35,06", "x", "---")), day.indicators());
	}

	@Test
	void shouldReadOldLayoutWithIndicatorsInStocksSheet() throws IOException {
		List<List<Object>> stocks = new ArrayList<>(OLD_HEADER);
		stocks.add(cells(" PLADVPL00011", "med", "ADV.PL", 3.65, -1.5, 3.7, 3.5, 3.8, 52.0, 19469.0, 142919.0, 15.33, 7.21, 2.13,
				18.6, "---"));
		stocks.add(cells("PLALMST00010", "bdu", "ALUMAST", 4.42, 0.0, "---", "---", "---", 0.0, 0.0, 0.0, "---", "---", "---", "---",
				"---"));

		GpwNewConnectDay.Day day = GpwNewConnectDay.parse(workbook(false, stocks, null), SESSION);

		assertEquals(List.of("14-04-2020", "PLADVPL00011", "PLN", "3,7000", "3,8000", "3,5000", "3,6500", "-1,50", "19 469", "52",
				"142,92"), day.quotes().getFirst().cells());
		assertEquals("ADV.PL", day.quotes().getFirst().name());
		assertEquals(List.of(List.of("1", "PLADVPL00011", "ADV.PL", "med", "4 200 000", "15,33", "7,21", "", "", "2,13", "18,6",
				"---")), day.indicators());
	}

	@Test
	void shouldSkipRowsWithoutClosingPriceOrChange() throws IOException {
		List<List<Object>> stocks = new ArrayList<>(MODERN_HEADER);
		stocks.add(modernRow("PLAAAAA00011", "AAA", "---", 0.0, "---", "---", "---", 0.0, 0.0, 0.0));
		stocks.add(modernRow("PLBBBBB00011", "BBB", 2.0, "abc", 2.0, 2.0, 2.0, 1.0, 1.0, 2.0));
		stocks.add(modernRow("PLCCCCC00011", "CCC", 3.0, 0.0, 3.0, 3.0, 3.0, 1.0, 1.0, 3.0));

		GpwNewConnectDay.Day day = GpwNewConnectDay.parse(workbook(false, stocks, null), SESSION);

		assertEquals(List.of("PLCCCCC00011"), day.quotes().stream().map(line -> line.cells().get(1)).toList());
	}

	@Test
	void shouldEncodeNamesLikeGpwPages() throws IOException {
		List<List<Object>> stocks = new ArrayList<>(MODERN_HEADER);
		stocks.add(modernRow("PLAAAAA00011", "ŻYWIEC SA", 3.0, 0.0, 3.0, 3.0, 3.0, 1.0, 1.0, 3.0));

		GpwNewConnectDay.Day day = GpwNewConnectDay.parse(workbook(true, stocks, null), SESSION);

		assertEquals("%C5%BBYWIEC%20SA", day.quotes().getFirst().name());
	}

	@Test
	void shouldFailWithoutStocksSheetOrHeader() {
		byte[] noHeader = workbook(false, List.of(cells("Kod"), cells("ISIN")), null);
		IOException error = assertThrows(IOException.class, () -> GpwNewConnectDay.parse(noHeader, SESSION));
		assertTrue(error.getMessage().contains("No 'isin code' header in sheet 'akcje'"), error.getMessage());
		assertThrows(IOException.class, () -> GpwNewConnectDay.parse("PK not a zip".getBytes(StandardCharsets.US_ASCII), SESSION));
	}

	@Test
	void shouldRecognizeWorkbooksAndMissingFiles() {
		byte[] page404 = "<!DOCTYPE html><html><head><title>404</title></head><body>page-404</body></html>"
				.getBytes(StandardCharsets.UTF_8);
		assertTrue(GpwNewConnectDay.isWorkbook(workbook(false, MODERN_HEADER, null)));
		assertTrue(GpwNewConnectDay.isWorkbook(workbook(true, MODERN_HEADER, null)));
		assertFalse(GpwNewConnectDay.isWorkbook(page404));
		assertTrue(GpwNewConnectDay.isMissing(page404));
		assertFalse(GpwNewConnectDay.isMissing("<html><body>cut".getBytes(StandardCharsets.UTF_8)));
		assertFalse(GpwNewConnectDay.isMissing(workbook(true, MODERN_HEADER, null)));
	}

	@Test
	void shouldRecognizeIsin() {
		assertTrue(GpwNewConnectDay.isIsin("PLCRPJR00019"));
		assertTrue(GpwNewConnectDay.isIsin("NL0010391108"));
		assertFalse(GpwNewConnectDay.isIsin("P1CRPJR00019"));
		assertFalse(GpwNewConnectDay.isIsin("PLCRPJR0001X"));
		assertFalse(GpwNewConnectDay.isIsin("PLCRPJR0001"));
		assertFalse(GpwNewConnectDay.isIsin("PLCRPjR00019"));
		assertFalse(GpwNewConnectDay.isIsin("Razem"));
	}
}
