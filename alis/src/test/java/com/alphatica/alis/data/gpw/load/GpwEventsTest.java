package com.alphatica.alis.data.gpw.load;

import com.alphatica.alis.data.gpw.build.GpwDataBuilder;
import com.alphatica.alis.data.gpw.download.GpwFullDownload;
import com.alphatica.alis.data.gpw.download.GpwRawFiles;
import com.alphatica.alis.data.gpw.load.GpwEvent.Kind;
import com.alphatica.alis.data.gpw.load.GpwEvent.Severity;
import com.alphatica.alis.data.time.Time;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpwEventsTest {

	private static final LocalDate START = LocalDate.of(2010, 1, 4);

	@TempDir
	Path gpw;

	@BeforeEach
	void data() throws IOException {
		raw("FILLER", rows("PLFILLER0001", 0, 200, 1, 100));
		List<List<String>> alfa = rows("PLALFA000001", 0, 100, 10, 100);
		alfa.addAll(rows("PLALFA000001", 100, 200, 9, 100));
		raw("ALFA", alfa);
		raw("BETA", rows("PLBETA000001", 0, 100, 5, 100));
		raw("GAMMA", rows("PLBETA000001", 100, 200, 5, 100));
		raw("DELTA", rows("PLDELTA00001", 50, 200, 7, 100));
		List<List<String>> mol = rows("HU0000068952", 0, 100, 334, 100);
		mol.addAll(rows("HU0000153937", 100, 200, 41.75, 100));
		raw("MOL", mol);
		raw("ROBYG", rows("PLROBYG00016", 0, 50, 20, 100), rows("PLROBYG00321", 150, 200, 4, 100));
		List<List<String>> susp = rows("PLSUSP000001", 0, 170, 3, 100);
		susp.addAll(rows("PLSUSP000001", 170, 200, 3, 0));
		raw("SUSP", susp);
		raw("GONE", rows("PLGONE000001", 0, 190, 8, 100));
		raw("GONEAGAIN", rows("PLGONE000002", 190, 200, 8, 100));
		tickers("PLALFA000001,ALF", "PLBETA000001,BET", "PLDELTA00001,DEL", "HU0000153937,MOL", "PLROBYG00016,ROB",
				"PLROBYG00321,ROB", "PLSUSP000001,SUS", "PLGONE000001,GON", "PLGONE000002,GOA");
		build();
	}

	@Test
	void shouldListStateEventsFirstThenNewestDetectedByKindAndNewestDate() throws Exception {
		Files.writeString(gpw.resolve("delisted.csv"), "date,ticker,price\n" + time(60) + ",del,\n");
		raw("NEWCO", rows("PLNEWCO00001", 60, 200, 2, 100));
		build(LocalDate.of(2026, 12, 20));

		List<GpwEvent> events = collect();

		assertEquals(Kind.DELISTING_PROBLEM, events.getFirst().kind());
		int firstLogged = (int) events.stream().filter(event -> event.detected() == null).count();
		assertTrue(events.subList(firstLogged, events.size()).stream().allMatch(event -> event.detected() != null));
		GpwEvent newest = events.get(firstLogged);
		assertEquals(Kind.NEW_COMPANY, newest.kind());
		assertEquals("newco", newest.ticker());
		assertEquals(new Time(20261220), newest.detected());
		List<GpwEvent> older = events.subList(firstLogged + 1, events.size());
		assertTrue(older.stream().allMatch(event -> event.detected().equals(new Time(20261214))), older.toString());
		for (int i = 1; i < older.size(); i++) {
			GpwEvent previous = older.get(i - 1);
			GpwEvent current = older.get(i);
			assertTrue(previous.kind().compareTo(current.kind()) < 0
					|| previous.kind() == current.kind() && previous.time().time() >= current.time().time(), previous + " / " + current);
		}
	}

	@Test
	void shouldKeepDetectedDatesOnNextBuild() throws Exception {
		List<GpwEvent> before = logged(collect());

		build(LocalDate.of(2026, 12, 20));

		assertEquals(before, logged(collect()));
		assertTrue(before.stream().allMatch(event -> event.detected().equals(new Time(20261214))));
	}

	@Test
	void shouldKeepOneEntryWithNewestDescriptionAndFirstDetectedDate() throws Exception {
		Path file = gpw.resolve("data/events.csv");
		List<GpwEvent> edited = GpwEventFile.read(file).stream()
				.map(event -> event.kind() == Kind.NEW_COMPANY && event.ticker().equals("del")
						? new GpwEvent(event.severity(), event.kind(), event.ticker(), event.time(), new Time(20250101), "old text", "",
						false)
						: event)
				.toList();
		GpwEventFile.write(file, edited);

		build(LocalDate.of(2026, 12, 20));

		GpwEvent event = only(collect(), Kind.NEW_COMPANY, "del");
		assertEquals(new Time(20250101), event.detected());
		assertTrue(event.description().startsWith("New company DELTA"), event.description());
	}

	@Test
	void shouldKeepLoggedEventsThatAreNoLongerFound() throws Exception {
		Path file = gpw.resolve("data/events.csv");
		List<GpwEvent> log = new ArrayList<>(GpwEventFile.read(file));
		log.add(new GpwEvent(Severity.INFO, Kind.RENAME, "zzz", time(5), new Time(20250101), "Renamed A -> B (PLZZZ0000001)", "", false));
		GpwEventFile.write(file, log);

		build(LocalDate.of(2026, 12, 20));

		assertEquals(new Time(20250101), only(collect(), Kind.RENAME, "zzz").detected());
	}

	@Test
	void shouldStartNewLogFromOldEventsFile() throws Exception {
		Files.writeString(gpw.resolve("data/events.csv"), GpwEventFile.OLD_HEADER + "\nINFO,RENAME,\"zzz\"," + time(5).time()
				+ ",\"Renamed A -> B\",\"\"\n");

		assertEquals(null, only(collect(), Kind.RENAME, "zzz").detected());

		build(LocalDate.of(2026, 12, 20));

		List<GpwEvent> events = collect();
		assertTrue(events.stream().noneMatch(event -> event.ticker().equals("zzz")));
		assertEquals(new Time(20261214), only(events, Kind.PRICE_ADJUSTMENT, "alf").detected());
		assertEquals(new Time(20261220), only(events, Kind.NEW_COMPANY, "del").detected());
	}

	@Test
	void shouldLogRemovedDataFilesOfOldTicker() throws Exception {
		raw("FILLER2", rows("PLFILLER0002", 0, 200, 1, 100));
		raw("FILLER3", rows("PLFILLER0003", 0, 200, 1, 100));
		build();
		tickers("PLALFA000001,ALF", "PLBETA000001,BET", "PLDELTA00001,DLT", "HU0000153937,MOL", "PLROBYG00016,ROB",
				"PLROBYG00321,ROB", "PLSUSP000001,SUS", "PLGONE000001,GON", "PLGONE000002,GOA");

		build(LocalDate.of(2026, 12, 20));

		assertFalse(Files.exists(gpw.resolve("data/stocks/del.csv")));
		assertTrue(Files.exists(gpw.resolve("data/stocks/dlt.csv")));
		GpwEvent event = only(collect(), Kind.DATA_FILE_REMOVED, "del");
		assertEquals(Severity.WARNING, event.severity());
		assertEquals(time(199), event.time());
		assertEquals(new Time(20261220), event.detected());
		assertEquals("Removed stocks/del.csv", event.description());
		assertEquals("Nothing to change: account.csv and delisted.csv do not use del.", event.help());
	}

	@Test
	void shouldGiveFixesOfRemovedTickerFromAccountAndDelisted() throws Exception {
		raw("FILLER2", rows("PLFILLER0002", 0, 200, 1, 100));
		raw("FILLER3", rows("PLFILLER0003", 0, 200, 1, 100));
		build();
		tickers("PLALFA000001,ALF", "PLBETA000001,BET", "PLDELTA00001,DLT", "HU0000153937,MOL", "PLROBYG00016,ROB",
				"PLROBYG00321,ROB", "PLSUSP000001,SUS", "PLGONE000001,GON", "PLGONE000002,GOA");
		build(LocalDate.of(2026, 12, 20));
		Files.writeString(gpw.resolve("delisted.csv"), "date,ticker,price\n" + time(70) + ",del,7\n");

		List<GpwEvent> events = collect(List.of(trade(60, "del", 7)));

		GpwEvent noData = only(events, Kind.NO_DATA, "del");
		assertEquals("Replace the del lines in account.csv with the lines of the right company.\n\nIf DELTA (PLDELTA00001):\n"
				+ row(60, "dlt", 7), noData.help());
		GpwEvent delisted = only(events, Kind.DELISTING_PROBLEM, "del");
		assertEquals(noData.help() + "\n\n" + delisted.help(), only(events, Kind.DATA_FILE_REMOVED, "del").help());
	}

	@Test
	void shouldGiveTheSameEventsWithoutRawFiles() throws Exception {
		List<GpwEvent> withRaw = collect();
		GpwFullDownload.deleteRecursively(gpw.resolve("raw"));

		assertEquals(withRaw, collect());
	}

	@Test
	void shouldAskForUpdateWhenEventsFileIsMissing() throws Exception {
		Files.delete(gpw.resolve("data/events.csv"));

		List<GpwEvent> events = collect();

		GpwEvent missing = only(events, Kind.EVENTS_MISSING, "");
		assertEquals("Nothing to change: the next Update & Load with a new session rebuilds events.csv.", missing.help());
		assertTrue(events.stream().noneMatch(event -> event.kind() == Kind.PRICE_ADJUSTMENT));
		assertEquals(1, events.stream().filter(event -> event.kind() == Kind.POTENTIAL_DELISTING).count());
	}

	@Test
	void shouldKeepQuotesAndCommasInEventsFile() throws Exception {
		Path file = gpw.resolve("events-test.csv");
		GpwEvent event = new GpwEvent(Severity.ERROR, Kind.RAW_PROBLEM, "", null, new Time(20261214), "a,b;\"c\"", "", false);

		GpwEventFile.write(file, List.of(event));

		assertEquals(List.of(event), GpwEventFile.read(file));
	}

	@Test
	void shouldListPriceAdjustmentHeldOnItsDay() throws Exception {
		GpwEvent event = only(collect(), Kind.PRICE_ADJUSTMENT, "alf");

		assertEquals(Severity.INFO, event.severity());
		assertEquals(time(100), event.time());
		assertEquals("DIVIDEND factor 0.900000, volume x1.111111, dividend 1.0000 (FACTOR)", event.description());
		assertEquals(new Time(20261214), event.detected());
		assertTrue(event.held());
	}

	@Test
	void shouldListNewCompaniesRenamesAndIsinChanges() throws Exception {
		List<GpwEvent> events = collect();

		assertEquals(time(50), only(events, Kind.NEW_COMPANY, "del").time());
		assertEquals("Renamed BETA -> GAMMA (PLBETA000001)", only(events, Kind.RENAME, "bet").description());
		assertEquals("ISIN HU0000068952 -> HU0000153937", only(events, Kind.ISIN_CHANGE, "mol").description());
		assertFalse(events.stream().anyMatch(event -> event.kind() == Kind.NEW_COMPANY && event.ticker().equals("alf")));
	}

	@Test
	void shouldReportOlderCompanyOfReusedTickerWithoutDelisting() throws Exception {
		GpwEvent event = only(collect(), Kind.TICKER_REUSE, "rob");

		assertEquals(Severity.ERROR, event.severity());
		assertEquals(time(50), event.time());
		assertTrue(event.help().endsWith("delisted.csv: " + time(50) + ",rob,<delisting price>"), event.help());
	}

	@Test
	void shouldAcceptReusedTickerClosedInDelisted() throws Exception {
		Files.writeString(gpw.resolve("delisted.csv"), "date,ticker,price\n" + time(50) + ",rob,19.5\n");

		assertTrue(collect().stream().noneMatch(event -> event.kind() == Kind.TICKER_REUSE));
	}

	@Test
	void shouldReportBrokenRawRowsAndDelistedLines() throws Exception {
		Files.writeString(gpw.resolve("raw/stocks/FILLER.csv"), "FILLER;broken\n", java.nio.file.StandardOpenOption.APPEND);
		Files.writeString(gpw.resolve("delisted.csv"), "date,ticker,price\n" + time(60) + ",del,\n");
		build();

		List<GpwEvent> events = collect();

		GpwEvent raw = only(events, Kind.RAW_PROBLEM, "");
		assertEquals(Severity.ERROR, raw.severity());
		assertTrue(raw.description().contains("expected 12 fields, got 2"), raw.description());
		assertEquals("Nothing to change: this row is left out of the data, the other rows of the file are used.", raw.help());
		GpwEvent delisted = only(events, Kind.DELISTING_PROBLEM, "");
		assertEquals("delisted.csv line 2: missing price: " + time(60) + ",del,", delisted.description());
		assertTrue(delisted.help().startsWith("Fix line 2 in " + delistedFile() + ": "), delisted.help());
		assertEquals(null, events.getFirst().time());
		assertEquals(new Time(20261214), raw.detected());
		assertTrue(Files.readString(gpw.resolve("data/events.csv")).contains("expected 12 fields, got 2"));
		assertFalse(Files.readString(gpw.resolve("data/problems.csv")).contains("RAW_PROBLEM"));
	}

	@Test
	void shouldWarnAboutHeldCompanyWithoutTurnover() throws Exception {
		GpwEvent event = only(collect(), Kind.POTENTIAL_SUSPENSION, "sus");

		assertEquals(Severity.WARNING, event.severity());
		assertEquals(time(170), event.time());
		assertTrue(event.description().startsWith("No turnover for 30 sessions since " + time(170)), event.description());
		assertEquals("Nothing to change: sus is still listed on GPW, only without turnover. If it stops being quoted, a Potential "
				+ "delisting event will give the line for delisted.csv.", event.help());
	}

	@Test
	void shouldWarnAboutHeldCompanyThatVanished() throws Exception {
		GpwEvent event = only(collect(), Kind.POTENTIAL_DELISTING, "gon");

		assertEquals(time(190), event.time());
		assertTrue(event.description().contains("possibly continued as GONEAGAIN (PLGONE000002)"), event.description());
		assertTrue(event.help().endsWith("delisted.csv: " + time(190) + ",gon,<delisting price> (buyout price, or 0 after bankruptcy)"),
				event.help());
	}

	@Test
	void shouldNotWarnAboutVanishedCompanyInDelisted() throws Exception {
		Files.writeString(gpw.resolve("delisted.csv"), "date,ticker,price\n" + time(190) + ",gon,8.0\n");

		assertTrue(collect().stream().noneMatch(event -> event.kind() == Kind.POTENTIAL_DELISTING));
	}

	@Test
	void shouldWarnAboutTickerWithoutDataWithCandidates() throws Exception {
		GpwEvent event = only(collect(), Kind.NO_DATA, "xyz");

		assertEquals(Severity.WARNING, event.severity());
		assertTrue(event.description().contains("candidates: ALFA (PLALFA000001)"), event.description());
		assertFalse(event.description().contains("BETA"), event.description());
		assertEquals("Replace the xyz lines in account.csv with the lines of the right company.\n\nIf ALFA (PLALFA000001):\n"
				+ row(20, "alf", 10), event.help());
	}

	@Test
	void shouldGiveReadyLinesForEachCandidate() throws Exception {
		raw("TWIN", rows("PLTWIN000001", 0, 200, 8, 100));
		build();

		GpwEvent event = only(collect(List.of(trade(20, "abc", 8), trade(30, "abc", 8))), Kind.NO_DATA, "abc");

		assertEquals("Replace the abc lines in account.csv with the lines of the right company.\n\nIf GONE (PLGONE000001):\n"
				+ row(20, "gon", 8) + "\n" + row(30, "gon", 8) + "\n\nIf TWIN (PLTWIN000001):\n" + row(20, "twin", 8) + "\n"
				+ row(30, "twin", 8), event.help());
	}

	@Test
	void shouldListAccountLinesWithoutCandidates() throws Exception {
		GpwEvent event = only(collect(List.of(trade(20, "qqq", 123))), Kind.NO_DATA, "qqq");

		assertEquals("In account.csv change ticker qqq to the GPW ticker of this company (Data → Markets) in these lines:\n"
				+ row(20, "qqq", 123), event.help());
	}

	@Test
	void shouldWarnAboutTransactionOnDayWithoutQuote() throws Exception {
		GpwEvent event = only(collect(List.of(trade(10, "gon", 8), trade(195, "gon", 8))), Kind.NO_SESSION, "gon");

		assertEquals(Severity.WARNING, event.severity());
		assertEquals(time(195), event.time());
		assertEquals("Replace this line in account.csv with the line of the right company:\n" + row(195, "gon", 8)
				+ "\n\nIf GONEAGAIN (PLGONE000002):\n" + row(195, "goa", 8), event.help());
	}

	@Test
	void shouldAskToFixDateOfTransactionWithoutQuoteAndCandidates() throws Exception {
		GpwEvent event = only(collect(List.of(trade(10, "gon", 8), trade(195, "gon", 123))), Kind.NO_SESSION, "gon");

		assertEquals("In account.csv fix the date of this line, gon has no quote on " + time(195) + " (last quote " + time(189) + "):\n"
				+ row(195, "gon", 123), event.help());
	}

	@Test
	void shouldGiveAccountAndDelistedFixesForRenamedMarket() throws Exception {
		noblebank();
		Files.writeString(gpw.resolve("delisted.csv"), "date,ticker,price\n" + time(100) + ",getinoble,3.0\n");

		List<GpwEvent> events = collect(List.of(trade(30, "getinoble", 3), trade(90, "getinoble", 1.5)));

		GpwEvent renamed = only(events, Kind.MARKET_RENAMED, "noblebank");
		assertEquals("Replace the getinoble lines from " + time(0) + ".." + time(99) + " in account.csv with:\n" + row(30, "noblebank", 3)
				+ "\n\nIn " + delistedFile() + " change getinoble to noblebank in the line for " + time(100) + ".", renamed.help());
		assertEquals(null, renamed.detected());
		assertEquals("In " + delistedFile() + " change getinoble to noblebank in the line for " + time(100) + " (last quoted on " + time(99)
				+ "): getinoble is quoted until " + time(199) + ".", only(events, Kind.DELISTING_PROBLEM, "getinoble").help());
	}

	@Test
	void shouldSayNothingToChangeForRenamedMarketUnusedInFiles() throws Exception {
		noblebank();

		GpwEvent event = only(collect(), Kind.MARKET_RENAMED, "noblebank");

		assertEquals("Nothing to change: account.csv and delisted.csv have no getinoble lines for PLNOBLE00017 (" + time(0) + ".." + time(99)
				+ "). Its quotes are in market noblebank, getinoble is PLGETBK00012.", event.help());
		assertEquals(new Time(20261214), event.detected());
	}

	@Test
	void shouldDropStateEventsThatAreNoLongerFound() throws Exception {
		noblebank();
		Path file = gpw.resolve("data/events.csv");
		List<GpwEvent> log = new ArrayList<>(GpwEventFile.read(file));
		log.add(new GpwEvent(Severity.WARNING, Kind.MARKET_RENAMED, "zzz", time(5), new Time(20250101), "Renamed [PLZZZ0000001] from a to zzz",
				"", false));
		log.add(new GpwEvent(Severity.ERROR, Kind.RAW_PROBLEM, "", null, new Time(20250101), "old raw problem", "", false));
		log.add(new GpwEvent(Severity.WARNING, Kind.NEWCONNECT_MISSING, "", time(1), new Time(20250101), "No NewConnect file", "", false));
		GpwEventFile.write(file, log);

		build(LocalDate.of(2026, 12, 20));

		List<GpwEvent> events = collect();
		assertTrue(events.stream().noneMatch(event -> event.ticker().equals("zzz") || event.description().startsWith("old raw")
				|| event.kind() == Kind.NEWCONNECT_MISSING), events.toString());
		assertEquals(new Time(20261214), only(events, Kind.MARKET_RENAMED, "noblebank").detected());
		assertFalse(Files.readString(gpw.resolve("data/problems.csv")).contains("MARKET_RENAMED"));
	}

	@Test
	void shouldGiveTickerReuseFixForIsinNotJoined() throws Exception {
		getin();

		List<GpwEvent> events = collect();

		GpwEvent reuse = only(events, Kind.TICKER_REUSE, "getin");
		assertTrue(reuse.help().endsWith("delisted.csv: " + time(100) + ",getin,<delisting price>"), reuse.help());
		assertEquals(reuse.help(), only(events, Kind.ISIN_NOT_JOINED, "getin").help());
	}

	@Test
	void shouldGiveHelpForEveryWarningAndError() throws Exception {
		noblebank();
		getin();
		Files.writeString(gpw.resolve("raw/stocks/FILLER.csv"), "FILLER;broken\n", java.nio.file.StandardOpenOption.APPEND);
		Files.writeString(gpw.resolve("delisted.csv"), "date,ticker,price\n" + time(60) + ",del,\n" + time(70) + ",nope,1\n");
		build();

		List<GpwEvent> events = collect(List.of(trade(10, "alf", 10), trade(10, "sus", 3), trade(10, "gon", 8), trade(20, "xyz", 10),
				trade(195, "gon", 8)));

		List<GpwEvent> problems = events.stream().filter(event -> event.severity() != Severity.INFO).toList();
		assertTrue(problems.size() >= 10, problems.toString());
		assertTrue(problems.stream().noneMatch(event -> event.help().isEmpty()), problems.toString());
	}

	@Test
	void shouldNotWarnAboutTransactionAfterNewestSession() throws Exception {
		assertTrue(collect().stream().noneMatch(event -> event.kind() == Kind.NO_SESSION));
	}

	private void noblebank() throws IOException {
		List<List<String>> getinoble = rows("PLNOBLE00017", 50, 100, 3, 100);
		getinoble.addAll(rows("PLGETBK00012", 100, 200, 1.5, 100));
		raw("NOBLEBANK", rows("PLNOBLE00017", 0, 50, 3, 100));
		raw("GETINOBLE", getinoble);
		raw("GETBANK", rows("PLGETBK00012", 80, 100, 1.5, 100));
		build();
	}

	private void getin() throws IOException {
		List<List<String>> getin = rows("PLGETIN00017", 0, 100, 3.55, 100);
		getin.addAll(rows("PLGETIN00025", 100, 200, 1.35, 100));
		raw("GETIN", getin);
		build();
	}

	private Path delistedFile() {
		return gpw.toAbsolutePath().normalize().resolve("delisted.csv");
	}

	private List<GpwEvent> collect() throws Exception {
		return collect(List.of(
				trade(10, "alf", 10),
				trade(10, "sus", 3),
				trade(10, "gon", 8),
				trade(20, "xyz", 10),
				trade(250, "bet", 5)));
	}

	private List<GpwEvent> collect(List<GpwTransaction> actions) throws Exception {
		GpwLoadResult loaded = GpwLoader.load(gpw);
		return GpwEvents.collect(gpw, loaded.data(), loaded.problems(), actions);
	}

	private void build() throws IOException {
		build(LocalDate.of(2026, 12, 14));
	}

	private void build(LocalDate today) throws IOException {
		GpwDataBuilder.build(gpw, new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8), today);
	}

	private static List<GpwEvent> logged(List<GpwEvent> events) {
		return events.stream().filter(event -> event.detected() != null).toList();
	}

	private static GpwTransaction trade(int day, String ticker, double price) {
		return new GpwTransaction(ticker, time(day), true, price, 10, row(day, ticker, price));
	}

	private static String row(int day, String ticker, double price) {
		return time(day).time() + ",Trade," + ticker + ",Buy," + price + ",10,0.00 # note";
	}

	private static GpwEvent only(List<GpwEvent> events, Kind kind, String ticker) {
		List<GpwEvent> found = events.stream().filter(event -> event.kind() == kind && event.ticker().equals(ticker)).toList();
		assertEquals(1, found.size(), kind + " " + ticker + ": " + found);
		return found.getFirst();
	}

	private void tickers(String... lines) throws IOException {
		Files.writeString(gpw.resolve("tickers.csv"), "isin,ticker\n" + String.join("\n", lines) + "\n");
	}

	@SafeVarargs
	private void raw(String name, List<List<String>>... parts) throws IOException {
		List<List<String>> rows = new ArrayList<>();
		for (List<List<String>> part : parts) {
			rows.addAll(part);
		}
		GpwRawFiles.write(gpw.resolve("raw/stocks"), name, rows);
	}

	private static List<List<String>> rows(String isin, int from, int to, double close, long volume) {
		List<List<String>> rows = new ArrayList<>();
		for (int day = from; day < to; day++) {
			String price = String.format(Locale.US, "%.4f", close).replace('.', ',');
			rows.add(List.of(START.plusDays(day).format(DateTimeFormatter.ofPattern("dd-MM-yyyy")), isin, "PLN", price, price, price,
					price, "0,00", Long.toString(volume), volume > 0 ? "1" : "0", volume > 0 ? "1,00" : "0,00"));
		}
		return rows;
	}

	private static Time time(int day) {
		return Time.of(START.plusDays(day));
	}
}
