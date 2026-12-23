package com.alphatica.alis.data.gpw.download;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpwFullDownloadTest {

	private static final String LIST_URL = "https://www.gpw.pl/ajaxindex.php?action=GPWQuotationsArchive&start=ajaxInstrument&type=%s&date=";
	private static final String PAGE_URL = "https://www.gpw.pl/archiwum-notowan-full?type=%s&date=&instrument=%s";
	private static final String CARD_URL =
			"https://www.gpw.pl/ajaxindex.php?start=infoTab&format=html&action=GPWListaSp&gls_isin=%s&lang=PL";
	private static final String COLUMNS = "<th>Data sesji</th><th>Kod ISIN</th><th>Waluta</th><th>Kurs otwarcia</th>"
			+ "<th>Kurs maksymalny</th><th>Kurs minimalny</th><th>Kurs zamknięcia</th><th>Zmiana kursu %</th>"
			+ "<th>Wolumen obrotu (w szt.)</th><th>Liczba transakcji</th><th>Wartość obrotu (w tys.)</th>";

	@TempDir
	Path gpw;

	private final GpwRequesterTest.FakeHttp http = new GpwRequesterTest.FakeHttp();
	private final List<String> reports = new ArrayList<>();
	private final AtomicBoolean cancelled = new AtomicBoolean();
	private long now = 1_000_000;

	@Test
	void shouldDownloadBuildAndCleanUp() throws IOException {
		http.answer(PAGE_URL.formatted("10", "PKOBP"), page(row("04-01-2005", "PLPKO0000016", "28,5000")).getBytes(StandardCharsets.UTF_8));
		answerEverything();

		download().run();

		assertTrue(Files.exists(gpw.resolve("raw/stocks/PKOBP.csv")));
		assertTrue(Files.exists(gpw.resolve("raw/indices/WIG20.csv")));
		assertEquals("isin,ticker\nPLKGHM000017,KGH\nPLPKO0000016,PKO\n", Files.readString(gpw.resolve("tickers.csv")));
		assertTrue(Files.exists(gpw.resolve("data/stocks/pko.csv")));
		assertTrue(Files.exists(gpw.resolve("data/indices/wig20.csv")));
		assertEquals("last_session\n20050104\n", Files.readString(gpw.resolve("state.csv")));
		List<String> events = Files.readAllLines(gpw.resolve("data/events.csv"));
		assertEquals("INFO,NEW_COMPANY,\"pko\",20050104,20261214,\"New company PKOBP (PLPKO0000016)\",\"\"", events.get(1));
		assertFalse(Files.exists(gpw.resolve("cache_full_20261214")));
		assertEquals(List.of("PAGES 0/3 -1", "PAGES 1/3 7", "PAGES 2/3 4", "PAGES 3/3 0"),
				reports.stream().filter(report -> report.startsWith("PAGES")).toList());
		assertTrue(Files.exists(gpw.resolve("raw/indicators/20050104.csv")));
		assertEquals(List.of("INSTRUMENTS", "PAGES", "RAW", "NEWCONNECT", "TICKERS", "MONTHLY", "DATA", "INDICATORS"),
				reports.stream().map(report -> report.split(" ")[0]).distinct().toList());
	}

	@Test
	void shouldResumeFromExistingCache() throws IOException {
		answerEverything();
		new GpwPageCache(gpw.resolve("cache_full_20261201")).write(
				GpwPageCache.instrumentKey(GpwInstrumentType.STOCK, new GpwInstrumentName("KGHM")),
				page(row("03-01-2005", "PLKGHM000017", "100,0000")).getBytes(StandardCharsets.UTF_8));

		download().run();

		assertFalse(http.requests.contains(PAGE_URL.formatted("10", "KGHM")));
		assertTrue(http.requests.contains(PAGE_URL.formatted("10", "PKOBP")));
		assertFalse(Files.exists(gpw.resolve("cache_full_20261201")));
		assertTrue(Files.exists(gpw.resolve("data/stocks/kghm.csv")));
	}

	@Test
	void shouldSaveLastSessionBeforeDownloadStartedWhenResumedOnLaterDay() throws IOException {
		new GpwPageCache(gpw.resolve("cache_full_20261211")).write(
				GpwPageCache.instrumentKey(GpwInstrumentType.STOCK, new GpwInstrumentName("KGHM")),
				page(row("10-12-2026", "PLKGHM000017", "100,0000"), row("11-12-2026", "PLKGHM000017", "101,0000"))
						.getBytes(StandardCharsets.UTF_8));
		http.answerAll(GpwStatisticsTestFiles.MONTHLY_PREFIX, GpwStatisticsTestFiles.NOT_FOUND);
		http.answer(GpwStatisticsTestFiles.INDICATORS_URL, GpwStatisticsTestFiles.indicatorsPage("", ""));
		answerLists(http);
		http.answer(PAGE_URL.formatted("10", "PKOBP"), page(row("10-12-2026", "PLPKO0000016", "28,0000"),
				row("11-12-2026", "PLPKO0000016", "28,5000"), row("14-12-2026", "PLPKO0000016", "29,0000")).getBytes(StandardCharsets.UTF_8));
		http.answer(PAGE_URL.formatted("1", "WIG20"), page(row("14-12-2026", "PL9999999987", "1 962,8500")).getBytes(StandardCharsets.UTF_8));
		http.answer(CARD_URL.formatted("PLKGHM000017"), card("KGHM", "KGH"));
		http.answer(CARD_URL.formatted("PLPKO0000016"), card("PKOBP", "PKO"));
		http.answerAll(GpwNewConnectTestFiles.URL_PREFIX, GpwNewConnectTestFiles.day("PLNCCO000011", "NCCO", 2));

		download().run();

		assertEquals("last_session\n20261210\n", Files.readString(gpw.resolve("state.csv")));
		assertEquals(List.of(GpwNewConnectTestFiles.URL_PREFIX + "20261210.xls"),
				http.requests.stream().filter(url -> url.startsWith(GpwNewConnectTestFiles.URL_PREFIX)).toList());
		assertEquals(2, Files.readAllLines(gpw.resolve("raw/newconnect/stocks/NCCO.csv")).size());
		assertEquals(List.of(), GpwNewConnectRaw.missing(GpwNewConnectRaw.directory(gpw)));
		assertTrue(Files.exists(gpw.resolve("raw/indicators/20261214.csv")));
		assertFalse(Files.exists(gpw.resolve("cache_full_20261211")));
	}

	@Test
	void shouldKeepProgressWhenGpwStopsResponding() throws IOException {
		GpwRequesterTest.FakeHttp failing = new GpwRequesterTest.FakeHttp();
		answerLists(failing);
		failing.answer(PAGE_URL.formatted("10", "KGHM"), page(row("03-01-2005", "PLKGHM000017", "100,0000")).getBytes(StandardCharsets.UTF_8));
		failing.fail(PAGE_URL.formatted("10", "PKOBP"), 5);

		assertThrows(GpwNotRespondingException.class, () -> download(failing).run());

		Path cache = gpw.resolve("cache_full_20261214");
		assertTrue(Files.exists(cache.resolve("10/instrument/KGHM.html.gz")));
		assertFalse(Files.exists(gpw.resolve("state.csv")));
		assertFalse(Files.exists(gpw.resolve("raw")));
	}

	@Test
	void shouldStopWhenCancelledAndKeepCache() throws IOException {
		answerEverything();
		GpwProgress cancelAfterFirstPage = (stage, done, total, secondsLeft) -> {
			if (stage == GpwStage.PAGES && done == 1) {
				cancelled.set(true);
			}
		};

		GpwFullDownload download = new GpwFullDownload(gpw, requester(http), cancelAfterFirstPage, quiet(), LocalDate.of(2026, 12, 14));

		assertThrows(CancellationException.class, download::run);
		assertTrue(Files.exists(gpw.resolve("cache_full_20261214/10/instrument/KGHM.html.gz")));
		assertFalse(Files.exists(gpw.resolve("cache_full_20261214/10/instrument/PKOBP.html.gz")));
		assertFalse(Files.exists(gpw.resolve("state.csv")));
	}

	@Test
	void shouldSkipCardThatKeepsFailing() throws IOException {
		answerLists(http);
		http.answer(PAGE_URL.formatted("10", "KGHM"), page(row("04-01-2005", "PLKGHM000017", "100,0000")).getBytes(StandardCharsets.UTF_8));
		http.answer(PAGE_URL.formatted("10", "PKOBP"), page(row("04-01-2005", "PLPKO0000016", "28,0000")).getBytes(StandardCharsets.UTF_8));
		http.answer(PAGE_URL.formatted("1", "WIG20"), page(row("04-01-2005", "PL9999999987", "1 962,8500")).getBytes(StandardCharsets.UTF_8));
		http.answer(CARD_URL.formatted("PLKGHM000017"), card("KGHM", "KGH"));
		http.fail(CARD_URL.formatted("PLPKO0000016"), 5);
		http.answerAll(GpwStatisticsTestFiles.MONTHLY_PREFIX, GpwStatisticsTestFiles.NOT_FOUND);
		http.answer(GpwStatisticsTestFiles.INDICATORS_URL, GpwStatisticsTestFiles.indicatorsPage("", ""));

		download().run();

		assertEquals("isin,ticker\nPLKGHM000017,KGH\n", Files.readString(gpw.resolve("tickers.csv")));
		assertTrue(Files.exists(gpw.resolve("data/stocks/pkobp.csv")));
		assertEquals("last_session\n20050104\n", Files.readString(gpw.resolve("state.csv")));
	}

	@Test
	void shouldRefuseWhenDataIsAlreadyDownloaded() throws IOException {
		Files.writeString(gpw.resolve("state.csv"), "last_session\n20261211\n");

		assertThrows(IllegalStateException.class, () -> download().run());
		assertTrue(http.requests.isEmpty());
	}

	@Test
	void shouldAskOnlyForIsinsWithoutTickerAfterResume() throws IOException {
		answerEverything();
		Files.writeString(gpw.resolve("tickers.csv"), "isin,ticker\nPLKGHM000017,KGH\n");

		download().run();

		assertFalse(http.requests.contains(CARD_URL.formatted("PLKGHM000017")));
		assertTrue(http.requests.contains(CARD_URL.formatted("PLPKO0000016")));
	}

	private GpwFullDownload download() {
		return download(http);
	}

	private GpwFullDownload download(GpwHttp transport) {
		GpwProgress progress = (stage, done, total, secondsLeft) -> reports.add(stage + " " + done + "/" + total + " " + secondsLeft);
		return new GpwFullDownload(gpw, requester(transport), progress, quiet(), LocalDate.of(2026, 12, 14));
	}

	private GpwRequester requester(GpwHttp transport) {
		return new GpwRequester(transport, 3000, () -> 500, () -> now, millis -> now += millis, cancelled::get, quiet(), url -> {
		});
	}

	private static PrintStream quiet() {
		return new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
	}

	private void answerEverything() {
		http.answerAll(GpwStatisticsTestFiles.MONTHLY_PREFIX, GpwStatisticsTestFiles.NOT_FOUND);
		http.answer(GpwStatisticsTestFiles.INDICATORS_URL, GpwStatisticsTestFiles.indicatorsPage("", ""));
		answerLists(http);
		http.answer(PAGE_URL.formatted("10", "KGHM"), page(row("03-01-2005", "PLKGHM000017", "100,0000"),
				row("04-01-2005", "PLKGHM000017", "101,0000")).getBytes(StandardCharsets.UTF_8));
		http.answer(PAGE_URL.formatted("10", "PKOBP"), page(row("03-01-2005", "PLPKO0000016", "28,0000"),
				row("04-01-2005", "PLPKO0000016", "28,5000")).getBytes(StandardCharsets.UTF_8));
		http.answer(PAGE_URL.formatted("1", "WIG20"), page(row("03-01-2005", "PL9999999987", "1 962,8500"))
				.getBytes(StandardCharsets.UTF_8));
		http.answer(CARD_URL.formatted("PLKGHM000017"), card("KGHM", "KGH"));
		http.answer(CARD_URL.formatted("PLPKO0000016"), card("PKOBP", "PKO"));
	}

	private static void answerLists(GpwRequesterTest.FakeHttp target) {
		target.answer(LIST_URL.formatted("10"), list("KGHM", "PKOBP"));
		target.answer(LIST_URL.formatted("1"), list("WIG20"));
	}

	private static byte[] list(String... names) {
		StringBuilder html = new StringBuilder("<select><option value=\"\">wybierz</option>");
		for (String name : names) {
			html.append("<option value=\"").append(name).append("\">").append(name).append("</option>");
		}
		return html.append("</select>").toString().getBytes(StandardCharsets.UTF_8);
	}

	private static byte[] card(String name, String ticker) {
		return ("<table><tr><th>Nazwa:</th><td>" + name + "</td></tr><tr><th>Skrót:</th><td>" + ticker + "</td></tr></table>")
				.getBytes(StandardCharsets.UTF_8);
	}

	private static String page(String... rows) {
		return "<html><body><table class=\"table footable\" data-sorting=\"true\"><thead><tr>" + COLUMNS + "</tr></thead><tbody>"
				+ String.join("", rows) + "</tbody></table></body></html>";
	}

	private static String row(String date, String isin, String price) {
		String time = date.substring(6) + date.substring(3, 5) + date.substring(0, 2);
		return "<tr><td class=\"left\" data-value=\"" + time + "\">" + date + "</td><td>" + isin + "</td><td>PLN</td>"
				+ ("<td>" + price + "</td>").repeat(4) + "<td>0,00</td><td>100</td><td>1</td><td>1,00</td></tr>";
	}
}
