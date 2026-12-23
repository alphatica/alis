package com.alphatica.alis.data.gpw.download;

import com.alphatica.alis.data.loader.DataProcessingException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpwTickerListBuilderTest {

	@TempDir
	Path gpwDirectory;

	@Test
	void shouldAskOnlyForIsinsOfLastSession() throws IOException {
		Path stocks = gpwDirectory.resolve("raw").resolve("stocks");
		GpwRawFiles.write(stocks, "PKOBP", List.of(row("21-08-2026", "PLPKO0000016"), row("24-08-2026", "PLPKO0000016")));
		GpwRawFiles.write(stocks, "SELVITA", List.of(row("21-08-2026", "PLSLVCR00029"), row("24-08-2026", "PLSLVCR00029")));
		GpwRawFiles.write(stocks, "HOLLYWOOD", List.of(row("29-04-2025", "PLHOLWD00017")));
		List<String> asked = new ArrayList<>();
		Map<String, String> cards = Map.of("PLPKO0000016", card("PKOBP", "PKO"), "PLSLVCR00029", "\r\n\r\n");

		String report = build(isin -> {
			asked.add(isin);
			return cards.get(isin).getBytes(StandardCharsets.UTF_8);
		});

		assertEquals(List.of("PLPKO0000016", "PLSLVCR00029"), asked);
		assertEquals("isin,ticker\nPLPKO0000016,PKO\n", Files.readString(gpwDirectory.resolve("tickers.csv")));
		assertTrue(report.contains("last session 20260824: 2 ISINs"), report);
		assertTrue(report.contains("PLSLVCR00029 SELVITA: not listed"), report);
		assertTrue(report.contains("Added 1, changed 0, unchanged 0, not listed 1, failed 0; tickers.csv has 1 entries"), report);
	}

	@Test
	void shouldReportChangedTicker() throws IOException {
		GpwRawFiles.write(gpwDirectory.resolve("raw").resolve("stocks"), "BUDIMEX", List.of(row("24-08-2026", "PLBUDMX00013")));
		Files.writeString(gpwDirectory.resolve("tickers.csv"), "isin,ticker\nPLBUDMX00013,BDX\n");

		String report = build(isin -> card("BUDIMEX", "BDM").getBytes(StandardCharsets.UTF_8));

		assertEquals("isin,ticker\nPLBUDMX00013,BDM\n", Files.readString(gpwDirectory.resolve("tickers.csv")));
		assertTrue(report.contains("PLBUDMX00013 BUDIMEX: BDM CHANGED (was BDX)"), report);
	}

	@Test
	void shouldSkipCardThatFailsAndContinue() throws IOException {
		Path stocks = gpwDirectory.resolve("raw").resolve("stocks");
		GpwRawFiles.write(stocks, "SHOPER", List.of(row("24-08-2026", "PLSHPR000021")));
		GpwRawFiles.write(stocks, "PKOBP", List.of(row("24-08-2026", "PLPKO0000016")));

		String report = build(isin -> {
			if ("PLSHPR000021".equals(isin)) {
				throw new DataProcessingException(DataProcessingException.Reason.LOAD_FAILED, new IOException("HTTP 500"));
			}
			return card("PKOBP", "PKO").getBytes(StandardCharsets.UTF_8);
		});

		assertEquals("isin,ticker\nPLPKO0000016,PKO\n", Files.readString(gpwDirectory.resolve("tickers.csv")));
		assertTrue(report.contains("PLSHPR000021 SHOPER: failed, skipped (java.io.IOException: HTTP 500)"), report);
		assertTrue(report.contains("Added 1, changed 0, unchanged 0, not listed 0, failed 1; tickers.csv has 1 entries"), report);
	}

	private String build(java.util.function.Function<String, byte[]> cards) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		GpwTickerListBuilder.build(gpwDirectory, cards, new PrintStream(out, true, StandardCharsets.UTF_8));
		return out.toString(StandardCharsets.UTF_8);
	}

	private static List<String> row(String date, String isin) {
		return List.of(date, isin, "PLN", "10,0000", "10,0000", "10,0000", "10,0000", "0,00", "100", "1", "1,00");
	}

	private static String card(String name, String ticker) {
		return "<table><tr><th>Nazwa:</th><td>" + name + "</td></tr><tr><th>Skrót:</th><td>" + ticker + "</td></tr></table>";
	}
}
