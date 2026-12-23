package com.alphatica.alis.data.gpw.download;

import com.alphatica.alis.data.gpw.build.GpwDataBuilder;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import static com.alphatica.alis.data.gpw.download.GpwXlsTestFiles.quote;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpwUpdaterTest {

	private static final String DAY_URL = "https://www.gpw.pl/archiwum-notowan?fetch=1&type=%s&instrument=&date=%s";
	private static final String CARD_URL =
			"https://www.gpw.pl/ajaxindex.php?start=infoTab&format=html&action=GPWListaSp&gls_isin=%s&lang=PL";
	private static final byte[] NO_DATA = "<html>Brak danych dla wybranych kryteriów.</html>".getBytes(StandardCharsets.UTF_8);
	private static final LocalDate START = LocalDate.of(2026, 7, 1);
	private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);
	private static final DateTimeFormatter RAW_DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy");

	@TempDir
	Path gpw;

	private final GpwRequesterTest.FakeHttp http = new GpwRequesterTest.FakeHttp();
	private long now = 1_000_000;

	@BeforeEach
	void downloadedData() throws IOException {
		List<List<String>> pko = new ArrayList<>();
		List<List<String>> old = new ArrayList<>();
		List<List<String>> wig = new ArrayList<>();
		for (LocalDate day = START; !day.isAfter(LocalDate.of(2026, 12, 9)); day = day.plusDays(1)) {
			boolean beforeDividend = day.isBefore(LocalDate.of(2026, 10, 1));
			pko.add(row(day, "PLPKO0000016", beforeDividend ? 110 : 99, 0));
			old.add(row(day, "PLOLD0000001", 10, 0));
			wig.add(row(day, "PL9999999987", 2000, 0));
		}
		GpwRawFiles.write(gpw.resolve("raw/stocks"), "PKOBP", pko);
		GpwRawFiles.write(gpw.resolve("raw/stocks"), "OLDNAME", old);
		GpwRawFiles.write(gpw.resolve("raw/indices"), "WIG20", wig);
		for (int filler = 1; filler <= 9; filler++) {
			List<List<String>> rows = new ArrayList<>();
			for (LocalDate day = START; !day.isAfter(LocalDate.of(2026, 12, 9)); day = day.plusDays(1)) {
				rows.add(row(day, "PLFILL00000" + filler, 5, 0));
			}
			GpwRawFiles.write(gpw.resolve("raw/stocks"), "FILLER" + filler, rows);
		}
		Files.writeString(gpw.resolve("tickers.csv"), "isin,ticker\nPLPKO0000016,PKO\n");
		GpwDataBuilder.build(gpw, quiet(), LocalDate.of(2026, 12, 1));
		GpwFullDownload.writeState(gpw.resolve("state.csv"), 20261209);
		GpwNewConnectRaw.addMissing(GpwNewConnectRaw.directory(gpw), List.of());
		http.answerAll(GpwNewConnectTestFiles.URL_PREFIX, GpwNewConnectTestFiles.day("PLNCCO000011", "NCCO", 2));
	}

	@Test
	void shouldAppendNewConnectRowsOfNewSessions() throws IOException {
		answerDays();

		updater().run();

		assertTrue(http.requests.contains(GpwNewConnectTestFiles.URL_PREFIX + "20261210.xls"));
		assertTrue(http.requests.contains(GpwNewConnectTestFiles.URL_PREFIX + "20261211.xls"));
		assertEquals(3, Files.readAllLines(gpw.resolve("raw/newconnect/stocks/NCCO.csv")).size());
		assertTrue(Files.readString(gpw.resolve("raw/newconnect/stocks/NCCO.csv")).contains("\nNCCO;11-12-2026;PLNCCO000011;PLN;"));
		assertTrue(Files.exists(gpw.resolve("raw/newconnect/indicators/20261211.csv")));
		assertEquals(List.of(), GpwNewConnectRaw.missing(GpwNewConnectRaw.directory(gpw)));
	}

	@Test
	void shouldStopBeforeDayWhoseNewConnectFileIsNotPublished() throws IOException {
		answerDays();
		http.answer(GpwNewConnectTestFiles.URL_PREFIX + "20261211.xls", GpwNewConnectTestFiles.PAGE_404);
		http.answer(GpwNewConnectTestFiles.URL_PREFIX + "20261211.xlsx", GpwNewConnectTestFiles.PAGE_404);

		updater().run();

		assertEquals("last_session\n20261210\n", Files.readString(gpw.resolve("state.csv")));
		assertFalse(Files.readString(gpw.resolve("raw/stocks/PKOBP.csv")).contains("11-12-2026"));
		assertFalse(Files.readString(gpw.resolve("raw/newconnect/stocks/NCCO.csv")).contains("11-12-2026"));
		assertFalse(http.requests.stream().anyMatch(url -> url.contains("14-12-2026")));
	}

	@Test
	void shouldDownloadNewConnectHistoryWhenMissing() throws IOException {
		GpwFullDownload.deleteRecursively(GpwNewConnectRaw.directory(gpw));
		answerDays();
		http.answer(GpwNewConnectTestFiles.URL_PREFIX + "20260701.xls", GpwNewConnectTestFiles.PAGE_404);
		http.answer(GpwNewConnectTestFiles.URL_PREFIX + "20260701.xlsx", GpwNewConnectTestFiles.PAGE_404);
		http.answer(GpwNewConnectTestFiles.URL_PREFIX + "20260702.xls", GpwNewConnectTestFiles.PAGE_404);
		http.answer(GpwNewConnectTestFiles.URL_PREFIX + "20260702.xlsx", GpwNewConnectTestFiles.day("PLNCCO000011", "NCCO", 3));

		updater().run();

		assertEquals(List.of(20260701), GpwNewConnectRaw.missing(GpwNewConnectRaw.directory(gpw)));
		List<String> rows = Files.readAllLines(gpw.resolve("raw/newconnect/stocks/NCCO.csv"));
		assertTrue(rows.get(1).startsWith("NCCO;02-07-2026;PLNCCO000011;PLN;3,0000;"), rows.get(1));
		assertTrue(rows.getLast().startsWith("NCCO;11-12-2026;"), rows.getLast());
		assertTrue(http.requests.contains(GpwNewConnectTestFiles.URL_PREFIX + "20260703.xlsx"));
		assertFalse(http.requests.contains(GpwNewConnectTestFiles.URL_PREFIX + "20260703.xls"));
		assertFalse(Files.exists(GpwNewConnectRaw.tempDirectory(gpw)));
		assertEquals("last_session\n20261211\n", Files.readString(gpw.resolve("state.csv")));
	}

	@Test
	void shouldAppendNewSessionsAskForNewTickersAndRebuildData() throws IOException {
		answerDays();

		updater().run();

		assertEquals("last_session\n20261211\n", Files.readString(gpw.resolve("state.csv")));
		assertTrue(Files.readString(gpw.resolve("raw/stocks/PKOBP.csv")).endsWith(
				"PKOBP;11-12-2026;PLPKO0000016;PLN;95,0000;95,0000;95,0000;95,0000;0,00;100;1;9,50\n"));
		assertTrue(Files.exists(gpw.resolve("raw/stocks/NEWNAME.csv")));
		assertTrue(Files.exists(gpw.resolve("raw/stocks/NEWCO.csv")));
		assertEquals("isin,ticker\nPLNEW0000001,NCO\nPLOLD0000001,NWN\nPLPKO0000016,PKO\n",
				Files.readString(gpw.resolve("tickers.csv")));
		assertTrue(Files.readString(gpw.resolve("data/stocks/pko.csv")).contains("20261211,95.0000"));
		assertTrue(Files.exists(gpw.resolve("data/stocks/nwn.csv")));
		assertEquals(List.of(
				"pko,1,PLPKO0000016,20261001,0.900000,1.111111,DIVIDEND,11.0000,FACTOR,20261201",
				"pko,1,PLPKO0000016,20261211,0.950000,1.052632,DIVIDEND,5.0000,FACTOR,20261214"),
				Files.readAllLines(gpw.resolve("data/adjustments.csv")).subList(1, 3));
		assertFalse(http.requests.contains(DAY_URL.formatted("1", "14-12-2026")));
		assertFalse(http.requests.stream().anyMatch(url -> url.contains("12-12-2026") || url.contains("13-12-2026")));
		assertFalse(http.requests.contains(CARD_URL.formatted("PLPKO0000016")));
		try (Stream<Path> files = Files.list(gpw)) {
			assertTrue(files.noneMatch(path -> path.getFileName().toString().startsWith("cache_update_")));
		}
	}

	@Test
	void shouldGiveSameDataAsRebuildingFromRaw() throws IOException {
		answerDays();
		updater().run();
		Path copy = Files.createDirectory(gpw.resolve("copy"));
		copyTree(gpw.resolve("raw"), copy.resolve("raw"));
		Files.copy(gpw.resolve("tickers.csv"), copy.resolve("tickers.csv"));

		GpwDataBuilder.build(copy, quiet(), TODAY);

		for (String file : List.of("stocks/pko.csv", "stocks/nwn.csv", "stocks/nco.csv", "indices/wig20.csv", "instruments.csv")) {
			assertEquals(Files.readString(gpw.resolve("data").resolve(file)), Files.readString(copy.resolve("data").resolve(file)), file);
		}
	}

	@Test
	void shouldResumeWithDaysAlreadyInCache() throws IOException {
		answerDays();
		GpwPageCache cache = new GpwPageCache(gpw.resolve("cache_update_20261213"));
		cache.write(GpwPageCache.dayKey(GpwInstrumentType.STOCK, "2026-12-10"), stocksOf10th());
		cache.write(GpwPageCache.dayKey(GpwInstrumentType.INDEX, "2026-12-10"), indicesOf("2026-12-10"));

		updater().run();

		assertFalse(http.requests.contains(DAY_URL.formatted("10", "10-12-2026")));
		assertTrue(http.requests.contains(DAY_URL.formatted("10", "11-12-2026")));
		assertEquals("last_session\n20261211\n", Files.readString(gpw.resolve("state.csv")));
	}

	@Test
	void shouldOnlyGetStatisticsWithoutNewSessions() throws IOException {
		GpwFullDownload.writeState(gpw.resolve("state.csv"), 20261211);
		http.answer(DAY_URL.formatted("10", "14-12-2026"), NO_DATA);
		answerStatistics();
		String adjustments = Files.readString(gpw.resolve("data/adjustments.csv"));

		updater().run();

		assertEquals("last_session\n20261211\n", Files.readString(gpw.resolve("state.csv")));
		assertEquals(adjustments, Files.readString(gpw.resolve("data/adjustments.csv")));
		assertEquals(DAY_URL.formatted("10", "14-12-2026"), http.requests.getFirst());
		assertEquals(263, http.requests.stream().filter(url -> url.startsWith(GpwStatisticsTestFiles.MONTHLY_PREFIX)).count());
		assertEquals(GpwStatisticsTestFiles.INDICATORS_URL, http.requests.getLast());
		assertTrue(Files.exists(gpw.resolve("raw/indicators/20261211.csv")));
	}

	@Test
	void shouldSaveMonthsAndIndicatorsWithNewSessions() throws IOException {
		answerDays();
		http.answer(GpwStatisticsTestFiles.MONTHLY_URL.formatted("202611"), GpwStatisticsTestFiles.kap(true, List.of(
				List.of(1, "PLPKO0000016", "PKOBP", 1250, 140275, 31358.98, 9.9, 57149, 12.8, 2.45, 5.5))));

		updater().run();

		assertEquals(GpwRawFiles.KAP_HEADER + "\n1;PLPKO0000016;PKOBP;1250;140275;31358.98;9.9;57149;12.8;2.45;5.5\n",
				Files.readString(gpw.resolve("raw/kap/202611.csv")));
		assertFalse(Files.exists(gpw.resolve("raw/kap/202610.csv")));
		assertTrue(Files.exists(gpw.resolve("raw/indicators/20261211.csv")));
	}

	@Test
	void shouldAppendToFilesWhoseNamesDifferOnlyInCaseWithoutAskingForTicker() throws IOException {
		List<List<String>> mwig = new ArrayList<>();
		List<List<String>> mixed = new ArrayList<>();
		for (LocalDate day = START; !day.isAfter(LocalDate.of(2026, 12, 9)); day = day.plusDays(1)) {
			mwig.add(row(day, "PL9999999029", 300, 0));
			mixed.add(row(day, "PLMIXED00011", 7, 0));
		}
		GpwRawFiles.write(gpw.resolve("raw/indices"), "mWIG40dvp", mwig);
		GpwRawFiles.write(gpw.resolve("raw/stocks"), "MixedCo", mixed);
		Files.writeString(gpw.resolve("tickers.csv"), "isin,ticker\nPLMIXED00011,MIX\nPLOLD0000001,OLD\nPLPKO0000016,PKO\n");
		answerStatistics();
		http.answer(DAY_URL.formatted("10", "10-12-2026"), GpwXlsTestFiles.xls(LocalDate.of(2026, 12, 10),
				quote("PKOBP", "PLPKO0000016", 100, 1.01, 100),
				quote("OLDNAME", "PLOLD0000001", 10, 0, 100),
				quote("MIXEDCO", "PLMIXED00011", 7, 0, 100)));
		http.answer(DAY_URL.formatted("1", "10-12-2026"), GpwXlsTestFiles.xls(LocalDate.of(2026, 12, 10),
				quote("WIG20", "PL9999999987", 2000, 0, 0),
				quote("MWIG40DVP", "PL9999999029", 300, 0, 0)));
		http.answer(DAY_URL.formatted("10", "11-12-2026"), NO_DATA);
		http.answer(DAY_URL.formatted("10", "14-12-2026"), NO_DATA);

		updater().run();

		assertEquals("last_session\n20261210\n", Files.readString(gpw.resolve("state.csv")));
		assertFalse(Files.exists(gpw.resolve("raw/indices/MWIG40DVP.csv")));
		assertFalse(Files.exists(gpw.resolve("raw/stocks/MIXEDCO.csv")));
		assertTrue(Files.readString(gpw.resolve("raw/indices/mWIG40dvp.csv")).contains("\nmWIG40dvp;10-12-2026;"));
		assertTrue(Files.readString(gpw.resolve("raw/stocks/MixedCo.csv")).contains("\nMixedCo;10-12-2026;"));
		assertFalse(http.requests.contains(CARD_URL.formatted("PLMIXED00011")));
		assertTrue(Files.readString(gpw.resolve("data/indices/mwig40dvp.csv")).contains("\n20261210,"));
	}

	@Test
	void shouldNotKeepNoDataInCacheSoDayPublishedLaterIsNotLost() throws IOException {
		http.fail(GpwStatisticsTestFiles.INDICATORS_URL, 5);
		answerDays();

		assertThrows(GpwNotRespondingException.class, () -> updater().run());

		GpwPageCache cache = new GpwPageCache(gpw.resolve("cache_update_20261214"));
		assertTrue(cache.contains(GpwPageCache.dayKey(GpwInstrumentType.STOCK, "2026-12-11")));
		assertFalse(cache.contains(GpwPageCache.dayKey(GpwInstrumentType.STOCK, "2026-12-14")));
		assertEquals("last_session\n20261209\n", Files.readString(gpw.resolve("state.csv")));
		http.answer(DAY_URL.formatted("10", "14-12-2026"), GpwXlsTestFiles.xls(TODAY, quote("PKOBP", "PLPKO0000016", 96, 1.05, 100),
				quote("NEWNAME", "PLOLD0000001", 10, 0, 100), quote("NEWCO", "PLNEW0000001", 5, 0, 100)));
		http.answer(DAY_URL.formatted("1", "14-12-2026"), indicesOf("2026-12-14"));

		updater().run();

		assertEquals("last_session\n20261214\n", Files.readString(gpw.resolve("state.csv")));
		assertTrue(Files.readString(gpw.resolve("raw/stocks/PKOBP.csv")).contains("\nPKOBP;14-12-2026;"));
	}

	@Test
	void shouldAskAgainForIsinWithoutTicker() throws IOException {
		answerStatistics();
		http.answer(DAY_URL.formatted("10", "10-12-2026"), GpwXlsTestFiles.xls(LocalDate.of(2026, 12, 10),
				quote("PKOBP", "PLPKO0000016", 100, 1.01, 100),
				quote("OLDNAME", "PLOLD0000001", 10, 0, 100)));
		http.answer(DAY_URL.formatted("1", "10-12-2026"), indicesOf("2026-12-10"));
		http.answer(DAY_URL.formatted("10", "11-12-2026"), NO_DATA);
		http.answer(DAY_URL.formatted("10", "14-12-2026"), NO_DATA);
		http.answer(CARD_URL.formatted("PLOLD0000001"), card("OLDNAME", "OLD"));

		updater().run();

		assertTrue(http.requests.contains(CARD_URL.formatted("PLOLD0000001")));
		assertFalse(http.requests.contains(CARD_URL.formatted("PLPKO0000016")));
		assertEquals("isin,ticker\nPLOLD0000001,OLD\nPLPKO0000016,PKO\n", Files.readString(gpw.resolve("tickers.csv")));
		assertTrue(Files.exists(gpw.resolve("data/stocks/old.csv")));
	}

	@Test
	void shouldReportStockRowWithBlankChangeAsRawProblem() throws IOException {
		answerStatistics();
		http.answer(DAY_URL.formatted("10", "10-12-2026"), GpwXlsTestFiles.xls(LocalDate.of(2026, 12, 10),
				new GpwXlsTestFiles.Quote("PKOBP", "PLPKO0000016", "PLN", 95, 95, 95, 95, Double.NaN, 100, 1, 9.5),
				quote("OLDNAME", "PLOLD0000001", 10, 0, 100)));
		http.answer(DAY_URL.formatted("1", "10-12-2026"), indicesOf("2026-12-10"));
		http.answer(DAY_URL.formatted("10", "11-12-2026"), NO_DATA);
		http.answer(DAY_URL.formatted("10", "14-12-2026"), NO_DATA);
		http.answer(CARD_URL.formatted("PLOLD0000001"), card("OLDNAME", "OLD"));

		updater().run();

		assertTrue(Files.readString(gpw.resolve("raw/stocks/PKOBP.csv")).contains("\nPKOBP;10-12-2026;PLPKO0000016;PLN;95,0000;95,0000;95,0000;95,0000;;100;1;9,50\n"));
		assertFalse(Files.readString(gpw.resolve("data/stocks/pko.csv")).contains("\n20261210,"));
		assertTrue(Files.readString(gpw.resolve("data/events.csv")).contains("invalid number '' in column 'Zmiana kursu %'"));
	}

	@Test
	void shouldStopBeforeDayWhoseIndicesAreNotPublished() throws IOException {
		answerStatistics();
		http.answer(DAY_URL.formatted("10", "10-12-2026"), stocksOf10th());
		http.answer(DAY_URL.formatted("1", "10-12-2026"), indicesOf("2026-12-10"));
		http.answer(DAY_URL.formatted("10", "11-12-2026"), GpwXlsTestFiles.xls(LocalDate.of(2026, 12, 11),
				quote("PKOBP", "PLPKO0000016", 95, 0, 100)));
		http.answer(DAY_URL.formatted("1", "11-12-2026"), NO_DATA);
		http.answer(CARD_URL.formatted("PLNEW0000001"), card("NEWCO", "NCO"));

		updater().run();

		assertEquals("last_session\n20261210\n", Files.readString(gpw.resolve("state.csv")));
		String pko = Files.readString(gpw.resolve("raw/stocks/PKOBP.csv"));
		assertTrue(pko.contains("\nPKOBP;10-12-2026;"));
		assertFalse(pko.contains("11-12-2026"));
		assertFalse(http.requests.stream().anyMatch(url -> url.contains("14-12-2026")));
	}

	@Test
	void shouldRefuseWithoutState() throws IOException {
		Files.delete(gpw.resolve("state.csv"));

		assertThrows(IllegalStateException.class, () -> updater().run());
		assertTrue(http.requests.isEmpty());
	}

	private void answerDays() {
		answerStatistics();
		http.answer(DAY_URL.formatted("10", "10-12-2026"), stocksOf10th());
		http.answer(DAY_URL.formatted("1", "10-12-2026"), indicesOf("2026-12-10"));
		http.answer(DAY_URL.formatted("10", "11-12-2026"), GpwXlsTestFiles.xls(LocalDate.of(2026, 12, 11),
				quote("PKOBP", "PLPKO0000016", 95, 0, 100),
				quote("NEWNAME", "PLOLD0000001", 10, 0, 100),
				quote("NEWCO", "PLNEW0000001", 5, 0, 100)));
		http.answer(DAY_URL.formatted("1", "11-12-2026"), indicesOf("2026-12-11"));
		http.answer(DAY_URL.formatted("10", "14-12-2026"), NO_DATA);
		http.answer(CARD_URL.formatted("PLOLD0000001"), card("NEWNAME", "NWN"));
		http.answer(CARD_URL.formatted("PLNEW0000001"), card("NEWCO", "NCO"));
	}

	private void answerStatistics() {
		http.answerAll(GpwStatisticsTestFiles.MONTHLY_PREFIX, GpwStatisticsTestFiles.NOT_FOUND);
		http.answer(GpwStatisticsTestFiles.INDICATORS_URL, GpwStatisticsTestFiles.indicatorsPage("", ""));
	}

	private static byte[] stocksOf10th() {
		return GpwXlsTestFiles.xls(LocalDate.of(2026, 12, 10),
				quote("PKOBP", "PLPKO0000016", 100, 1.01, 100),
				quote("OLDNAME", "PLOLD0000001", 10, 0, 100),
				quote("NEWCO", "PLNEW0000001", 5, 0, 100));
	}

	private static byte[] indicesOf(String date) {
		return GpwXlsTestFiles.xls(LocalDate.parse(date), quote("WIG20", "PL9999999987", 2000, 0, 0));
	}

	private GpwUpdater updater() {
		GpwRequester requester = new GpwRequester(http, 3000, () -> 500, () -> now, millis -> now += millis, () -> false, quiet(), url -> {
		});
		return new GpwUpdater(gpw, requester, (stage, done, total, secondsLeft) -> {
		}, quiet(), TODAY);
	}

	private static List<String> row(LocalDate day, String isin, double close, double change) {
		String price = String.format(Locale.US, "%.4f", close).replace('.', ',');
		return List.of(day.format(RAW_DATE), isin, "PLN", price, price, price, price,
				String.format(Locale.US, "%.2f", change).replace('.', ','), "100", "1", "1,00");
	}

	private static byte[] card(String name, String ticker) {
		return ("<table><tr><th>Nazwa:</th><td>" + name + "</td></tr><tr><th>Skrót:</th><td>" + ticker + "</td></tr></table>")
				.getBytes(StandardCharsets.UTF_8);
	}

	private static PrintStream quiet() {
		return new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8);
	}

	private static void copyTree(Path from, Path to) throws IOException {
		try (Stream<Path> paths = Files.walk(from)) {
			for (Path path : paths.toList()) {
				Path target = to.resolve(from.relativize(path).toString());
				if (Files.isDirectory(path)) {
					Files.createDirectories(target);
				} else {
					Files.copy(path, target);
				}
			}
		}
	}
}
