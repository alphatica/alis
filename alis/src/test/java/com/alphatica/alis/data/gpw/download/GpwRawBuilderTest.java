package com.alphatica.alis.data.gpw.download;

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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpwRawBuilderTest {

	private static final String HEADER = "Nazwa;Data sesji;Kod ISIN;Waluta;Kurs otwarcia;Kurs maksymalny;Kurs minimalny;"
			+ "Kurs zamknięcia;Zmiana kursu %;Wolumen obrotu (w szt.);Liczba transakcji;Wartość obrotu (w tys.)";
	private static final String COLUMNS = """
			<th class="left">Data sesji</th><th class="left">Kod ISIN</th><th>Waluta</th><th>Kurs otwarcia</th>
			<th>Kurs maksymalny</th><th>Kurs minimalny</th><th>Kurs zamknięcia</th><th>Zmiana kursu %</th>
			<th>Wolumen obrotu (w szt.)</th><th>Liczba transakcji</th><th>Wartość obrotu (w tys.)</th>""";

	@TempDir
	Path cacheDirectory;
	@TempDir
	Path gpwDirectory;

	private final List<String> progress = new ArrayList<>();
	private final GpwProgress recorder = new GpwProgress() {
		@Override
		public void report(GpwStage stage, int done, int total, long secondsLeft) {
			progress.add(stage + " " + done + "/" + total + " " + secondsLeft);
		}

		@Override
		public void file(String file) {
			progress.add(file);
		}
	};

	@Test
	void shouldWriteRowsFromTwoThousandFiveOn() throws IOException {
		cachePage(GpwInstrumentType.STOCK, "PKOBP", page(COLUMNS,
				row("30-12-2004", "PLPKO0000016", "PLN", "23,4000", "0,00", "1 000", "10", "23,40"),
				row("03-01-2005", "PLPKO0000016", "PLN", "23,5000", "0,43", "2 312 679", "13 451", "202 726,20"),
				row("04-01-2005", "PLPKO0000016", "PLN", "23,5000", "0,00", "0", "0", "0,00")));
		cachePage(GpwInstrumentType.STOCK, "BIG%202", page(COLUMNS,
				row("04-04-1995", "PLBIG0000016", "PLN", "1,0000", "0,00", "100", "1", "0,10")));
		cachePage(GpwInstrumentType.INDEX, "WIGTECHTR%C2%A0", page(COLUMNS,
				row("03-01-2005", "PL9999999987", "PLN", "1 234,56", "1,00", "0", "0", "0,00")));

		String report = build();

		Path raw = gpwDirectory.resolve("raw");
		assertEquals(HEADER + "\n"
						+ "PKOBP;03-01-2005;PLPKO0000016;PLN;23,5000;23,5000;23,5000;23,5000;0,43;2 312 679;13 451;202 726,20\n"
						+ "PKOBP;04-01-2005;PLPKO0000016;PLN;23,5000;23,5000;23,5000;23,5000;0,00;0;0;0,00\n",
				Files.readString(raw.resolve("stocks").resolve("PKOBP.csv"), StandardCharsets.UTF_8));
		assertEquals(HEADER + "\n"
						+ "WIGTECHTR%C2%A0;03-01-2005;PL9999999987;PLN;1 234,56;1 234,56;1 234,56;1 234,56;1,00;0;0;0,00\n",
				Files.readString(raw.resolve("indices").resolve("WIGTECHTR%C2%A0.csv"), StandardCharsets.UTF_8));
		assertFalse(Files.exists(raw.resolve("stocks").resolve("BIG%202.csv")));
		assertTrue(report.contains("2 pages, 1 files, 2 rows, 1 pages without rows from 20050101"), report);
		assertTrue(report.contains("Read back: 2 files, 3 rows, 0 problems"), report);
	}

	@Test
	void shouldReportEveryPageWithItsRawFile() throws IOException {
		cachePage(GpwInstrumentType.STOCK, "PKOBP", page(COLUMNS,
				row("03-01-2005", "PLPKO0000016", "PLN", "23,5000", "0,43", "100", "1", "2,35")));
		cachePage(GpwInstrumentType.STOCK, "EMPTY", "<html>Brak danych dla wybranych kryteriów.</html>");
		cachePage(GpwInstrumentType.INDEX, "WIG20", page(COLUMNS,
				row("03-01-2005", "PL9999999375", "PLN", "1 234,56", "1,00", "0", "0", "0,00")));

		build();

		assertEquals(List.of("RAW 0/3 -1",
				Path.of("raw", "stocks", "EMPTY.csv").toString(), "RAW 1/3 -1",
				Path.of("raw", "stocks", "PKOBP.csv").toString(), "RAW 2/3 -1",
				Path.of("raw", "indices", "WIG20.csv").toString(), "RAW 3/3 -1"), progress);
	}

	@Test
	void shouldLeaveExistingRawDirectoryUntouched() throws IOException {
		cachePage(GpwInstrumentType.STOCK, "PKOBP", page(COLUMNS,
				row("03-01-2005", "PLPKO0000016", "PLN", "23,5000", "0,43", "100", "1", "2,35")));
		Path existing = Files.createDirectories(gpwDirectory.resolve("raw").resolve("stocks")).resolve("OLD.csv");
		Files.writeString(existing, "old");

		ByteArrayOutputStream out = new ByteArrayOutputStream();
		boolean built = GpwRawBuilder.build(cacheDirectory, gpwDirectory, recorder, new PrintStream(out, true, StandardCharsets.UTF_8));

		assertFalse(built);
		assertTrue(progress.isEmpty());
		assertTrue(out.toString(StandardCharsets.UTF_8).contains("already exists, nothing changed"));
		try (var files = Files.list(existing.getParent())) {
			assertEquals(List.of(existing), files.toList());
		}
		assertEquals("old", Files.readString(existing));
	}

	@Test
	void shouldSkipPageWithoutTable() throws IOException {
		cachePage(GpwInstrumentType.STOCK, "EMPTY", "<html>Brak danych dla wybranych kryteriów.</html>");

		String report = build();

		assertFalse(Files.exists(gpwDirectory.resolve("raw").resolve("stocks").resolve("EMPTY.csv")));
		assertTrue(report.contains("1 pages, 0 files, 0 rows, 1 pages without rows from 20050101"), report);
	}

	@Test
	void shouldStopOnPageWithOtherColumns() throws IOException {
		cachePage(GpwInstrumentType.STOCK, "PKOBP", page(COLUMNS.replace("Waluta", "Currency"),
				row("03-01-2005", "PLPKO0000016", "PLN", "23,5000", "0,43", "100", "1", "2,35")));

		assertThrows(IllegalStateException.class, this::build);
	}

	private String build() throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		assertTrue(GpwRawBuilder.build(cacheDirectory, gpwDirectory, recorder, new PrintStream(out, true, StandardCharsets.UTF_8)));
		return out.toString(StandardCharsets.UTF_8);
	}

	private void cachePage(GpwInstrumentType type, String encodedName, String html) throws IOException {
		new GpwPageCache(cacheDirectory).write(GpwPageCache.instrumentKey(type, new GpwInstrumentName(encodedName)),
				html.getBytes(StandardCharsets.UTF_8));
	}

	private static String page(String columns, String... rows) {
		return "<html><body><table class=\"table footable\" data-sorting=\"true\">\n<thead><tr>" + columns + "</tr></thead>\n<tbody>\n"
				+ String.join("\n", rows) + "\n</tbody></table></body></html>";
	}

	private static String row(String date, String isin, String currency, String price, String change, String volume,
							  String trades, String turnover) {
		String time = date.substring(6) + date.substring(3, 5) + date.substring(0, 2);
		return "<tr>\n<td class=\"left\" data-value=\"" + time + "\">" + date + "</td>\n<td class=\"left\">" + isin + "</td>\n"
				+ "<td class=\"text-right\">" + currency + "</td>\n"
				+ ("<td class=\"text-right\">\n            " + price + "\n        </td>\n").repeat(4)
				+ "<td class=\"text-right\">\n            " + change + "\n        </td>\n"
				+ "<td class=\"text-right\">\n            " + volume + "\n        </td>\n"
				+ "<td class=\"text-right\">\n            " + trades + "\n        </td>\n"
				+ "<td class=\"text-right\">\n            " + turnover + "\n        </td>\n</tr>";
	}
}
