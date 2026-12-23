package com.alphatica.alis.data.gpw.build;

import com.alphatica.alis.data.gpw.download.GpwRawFiles;
import com.alphatica.alis.data.gpw.load.GpwEvent.Kind;
import com.alphatica.alis.data.gpw.load.GpwEventFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpwDataBuilderTest {

	private static final LocalDate START = LocalDate.of(2010, 1, 4);
	private static final DateTimeFormatter RAW_DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy");
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyyMMdd");

	@TempDir
	Path gpw;

	@Test
	void shouldKeepTwoCompaniesWithSameNameAndGapApart() throws IOException {
		writeRaw("stocks", "KRUK", rows("PLKRUK000019", 0, 100, 5.0), rows("PLKRK0000010", 200, 300, 40.0));
		writeRaw("stocks", "FILLER", rows("PLFILLER0001", 0, 300, 1.0));
		tickers("PLKRK0000010,KRU");

		build();

		assertEquals(100, quotes("stocks", "kru").size());
		assertEquals(time(200), quotes("stocks", "kru").getFirst()[0]);
		assertEquals(100, quotes("stocks", "kruk").size());
		assertEquals(List.of(
				"STOCK,kru,1,PLKRK0000010," + time(200) + "," + time(299) + ",KRUK",
				"STOCK,kruk,1,PLKRUK000019," + time(0) + "," + time(99) + ",KRUK"), instrumentsWithoutFiller());
	}

	@Test
	void shouldJoinIsinChangeWithSplitIntoOneCompany() throws IOException {
		List<List<String>> mol = new ArrayList<>(rows("HU0000068952", 0, 150, 334.0));
		mol.addAll(rows("HU0000153937", 150, 300, 41.75));
		mol.add(150, row("HU0000999999", 150, 41.75, 0.0, 0));
		writeRaw("stocks", "MOL", mol);
		tickers("HU0000153937,MOL");

		String report = build();

		List<String[]> quotes = quotes("stocks", "mol");
		assertEquals(300, quotes.size());
		assertEquals("41.7500", quotes.getFirst()[4]);
		assertEquals("800", quotes.getFirst()[5]);
		assertEquals(List.of("mol,1,HU0000153937," + time(150) + ",0.125000,8.000000,SPLIT,,FACTOR,20261214"), adjustments());
		assertEquals(List.of(
				"STOCK,mol,1,HU0000068952," + time(0) + "," + time(149) + ",MOL",
				"STOCK,mol,1,HU0000153937," + time(150) + "," + time(299) + ",MOL"), instruments());
		assertTrue(report.contains("Same company: HU0000068952 MOL -> HU0000153937 MOL"), report);
		assertTrue(report.contains("1 without a traded session"), report);
	}

	@Test
	void shouldNotJoinIsinChangeWithFaultyRatio() throws IOException {
		List<List<String>> getin = new ArrayList<>(rows("PLGETIN00017", 0, 150, 3.55));
		getin.addAll(rows("PLGETIN00025", 150, 300, 1.35));
		writeRaw("stocks", "GETINOBLE", getin);

		String report = build();

		assertEquals(300, quotes("stocks", "getinoble").size());
		assertEquals("3.5500", quotes("stocks", "getinoble").getFirst()[4]);
		assertTrue(adjustments().isEmpty());
		assertEquals(List.of(
				"STOCK,getinoble,1,PLGETIN00017," + time(0) + "," + time(149) + ",GETINOBLE",
				"STOCK,getinoble,2,PLGETIN00025," + time(150) + "," + time(299) + ",GETINOBLE"), instruments());
		assertTrue(report.contains("Not joined, ratio is not 1, n or 1/n: PLGETIN00017"), report);
		assertEquals(List.of("WARNING,ISIN_NOT_JOINED,\"getinoble\"," + time(150) + ",20261214,\"Not joined, ratio is not 1, n or 1/n: "
				+ "PLGETIN00017 GETINOBLE -> PLGETIN00025 GETINOBLE on " + time(150) + ", ratio 0.3803\",\"" + notJoined(150) + "\""),
				logged(Kind.ISIN_NOT_JOINED));
		assertEquals(List.of(), problems());
	}

	@Test
	void shouldReportAmbiguousIsinChangeAtEveryNewIsin() throws IOException {
		writeRaw("stocks", "XYZ", rows("PLAAA0000001", 0, 100, 10.0), twoIsins("PLBBB0000001", "PLCCC0000001", 100, 200));
		tickers("PLBBB0000001,BBB", "PLCCC0000001,CCC");

		String report = build();

		String description = "Ambiguous ISIN change after PLAAA0000001 XYZ: [PLBBB0000001, PLCCC0000001]";
		assertTrue(report.contains(description), report);
		assertEquals(List.of(
				"WARNING,ISIN_NOT_JOINED,\"bbb\"," + time(100) + ",20261214,\"" + description + "\",\"" + notJoined(100) + "\"",
				"WARNING,ISIN_NOT_JOINED,\"ccc\"," + time(100) + ",20261214,\"" + description + "\",\"" + notJoined(100) + "\""),
				logged(Kind.ISIN_NOT_JOINED));
	}

	@Test
	void shouldReportAmbiguousIsinChangeOnceWhenNewIsinsShareMarket() throws IOException {
		writeRaw("stocks", "XYZ", rows("PLAAA0000001", 0, 100, 10.0), twoIsins("PLBBB0000001", "PLCCC0000001", 100, 200));

		build();

		assertEquals(List.of(
				"ERROR,SERIES_SKIPPED,\"xyz\"," + time(100) + ",20261214,\"Overlapping xyz: [PLCCC0000001] skipped, overlaps "
						+ "[PLBBB0000001]\",\"Nothing to change in your files: quotes of [PLCCC0000001] are left out of the data, because "
						+ "market xyz already has [PLBBB0000001] then.\"",
				"WARNING,ISIN_NOT_JOINED,\"xyz\"," + time(100) + ",20261214,\"Ambiguous ISIN change after PLAAA0000001 XYZ: "
						+ "[PLBBB0000001, PLCCC0000001]\",\"" + notJoined(100) + "\""),
				logged(Kind.SERIES_SKIPPED, Kind.ISIN_NOT_JOINED));
	}

	@Test
	void shouldNotJoinOldIsinThatTradesOnUnderOtherName() throws IOException {
		writeRaw("stocks", "NWR", rows("NL0006282204", 0, 100, 10.0), rows("GB00B42CTW68", 100, 200, 10.0));
		writeRaw("stocks", "NWN", rows("NL0006282204", 100, 200, 10.0));

		build();

		assertEquals(200, quotes("stocks", "nwn").size());
		assertEquals(100, quotes("stocks", "nwr").size());
		assertEquals(List.of(
				"STOCK,nwn,1,NL0006282204," + time(0) + "," + time(199) + ",NWR|NWN",
				"STOCK,nwr,1,GB00B42CTW68," + time(100) + "," + time(199) + ",NWR"), instruments());
	}

	@Test
	void shouldKeepOneMarketAfterRenameWithSameIsin() throws IOException {
		writeRaw("stocks", "SELVITA", rows("PLSELVT00013", 0, 100, 10.0));
		writeRaw("stocks", "RYVU", rows("PLSELVT00013", 100, 200, 10.0));
		tickers("PLSELVT00013,RVU");

		build();

		assertEquals(200, quotes("stocks", "rvu").size());
		assertEquals(List.of("STOCK,rvu,1,PLSELVT00013," + time(0) + "," + time(199) + ",SELVITA|RYVU"), instruments());
	}

	@Test
	void shouldReportAdjustmentPendingInShortSeries() throws IOException {
		writeRaw("stocks", "YOUNG", rows("PLYOUNG00001", 0, 25, 100.0), rows("PLYOUNG00001", 25, 50, 20.0));
		writeRaw("stocks", "FILLER", rows("PLFILLER0001", 0, 50, 1.0));

		build();

		assertEquals("100.0000", quotes("stocks", "young").getFirst()[4]);
		assertTrue(adjustments().isEmpty());
		assertEquals(List.of("WARNING,ADJUSTMENT_PENDING,\"young\"," + time(25) + ",,\"Factor 0.2000 for PLYOUNG00001 not applied yet: "
				+ "48 sessions around, needs 60\",\"Nothing to change: Update & Load applies this adjustment once 60 sessions around " + time(25)
				+ " are available (now 48). Until then prices before " + time(25) + " are not adjusted for it.\""), problems());
	}

	@Test
	void shouldMakeTickerSafeForMarketName() throws IOException {
		writeRaw("stocks", "DOTTED", rows("PLDOTTED0001", 0, 100, 10.0));
		writeRaw("stocks", "ONLYDOT", rows("PLONLYDOT001", 0, 100, 10.0));
		tickers("PLDOTTED0001,A.B/C", "PLONLYDOT001,.");

		build();

		assertEquals(100, quotes("stocks", "a_b_c").size());
		assertEquals(100, quotes("stocks", "onlydot").size());
		assertEquals(List.of(
				"STOCK,a_b_c,1,PLDOTTED0001," + time(0) + "," + time(99) + ",DOTTED",
				"STOCK,onlydot,1,PLONLYDOT001," + time(0) + "," + time(99) + ",ONLYDOT"), instruments());
	}

	@Test
	void shouldApplyDividendFromSessionWithoutTurnover() throws IOException {
		List<List<String>> rows = new ArrayList<>(rows("PLSHDVL00010", 0, 100, 10.0));
		rows.add(row("PLSHDVL00010", 100, 9.0, 0.0, 0));
		rows.addAll(rows("PLSHDVL00010", 101, 200, 9.0));
		writeRaw("stocks", "SOHODEV", rows);

		build();

		List<String[]> quotes = quotes("stocks", "sohodev");
		assertEquals(199, quotes.size());
		assertFalse(quotes.stream().anyMatch(quote -> quote[0].equals(time(100))));
		assertEquals("9.0000", quotes.getFirst()[4]);
		assertEquals("111.111", quotes.getFirst()[5]);
		assertEquals(List.of("sohodev,1,PLSHDVL00010," + time(100) + ",0.900000,1.111111,DIVIDEND,1.0000,FACTOR,20261214"),
				adjustments());
	}

	@Test
	void shouldPutReusedTickerIntoSegmentsAndSkipOverlap() throws IOException {
		writeRaw("stocks", "ROBYG", rows("PLROBYG00016", 0, 100, 20.0), rows("PLROBYG00321", 200, 300, 4.0));
		writeRaw("stocks", "ROBOT", rows("PLROBOT00011", 250, 260, 1.0));
		writeRaw("stocks", "FILLER", rows("PLFILLER0001", 0, 300, 1.0));
		tickers("PLROBYG00016,ROB", "PLROBYG00321,ROB", "PLROBOT00011,ROB");

		String report = build();

		assertEquals(200, quotes("stocks", "rob").size());
		assertEquals(List.of(
				"STOCK,rob,1,PLROBYG00016," + time(0) + "," + time(99) + ",ROBYG",
				"STOCK,rob,2,PLROBYG00321," + time(200) + "," + time(299) + ",ROBYG"), instrumentsWithoutFiller());
		assertTrue(report.contains("Overlapping rob: [PLROBOT00011] skipped, overlaps [PLROBYG00321]"), report);
		assertEquals(List.of("ERROR,SERIES_SKIPPED,\"rob\"," + time(250) + ",20261214,\"Overlapping rob: [PLROBOT00011] skipped, "
				+ "overlaps [PLROBYG00321]\",\"Nothing to change in your files: quotes of [PLROBOT00011] are left out of the data, because "
				+ "market rob already has [PLROBYG00321] then.\""), logged(Kind.SERIES_SKIPPED));
	}

	@Test
	void shouldGiveOverlappingOlderCompanyItsPreviousName() throws IOException {
		writeRaw("stocks", "NOBLEBANK", rows("PLNOBLE00017", 0, 100, 3.0));
		writeRaw("stocks", "GETINOBLE", rows("PLNOBLE00017", 100, 200, 3.0), rows("PLGETBK00012", 200, 300, 1.4));
		writeRaw("stocks", "GETBANK", rows("PLGETBK00012", 150, 200, 1.5));
		writeRaw("stocks", "FILLER", rows("PLFILLER0001", 0, 300, 1.0));

		String report = build();

		assertEquals(150, quotes("stocks", "getinoble").size());
		assertEquals(200, quotes("stocks", "noblebank").size());
		assertEquals(List.of(
				"STOCK,getinoble,1,PLGETBK00012," + time(150) + "," + time(299) + ",GETBANK|GETINOBLE",
				"STOCK,noblebank,1,PLNOBLE00017," + time(0) + "," + time(199) + ",NOBLEBANK|GETINOBLE"), instrumentsWithoutFiller());
		assertTrue(report.contains("Renamed [PLNOBLE00017] from getinoble to noblebank, overlaps [PLGETBK00012]"), report);
		assertEquals(List.of("WARNING,MARKET_RENAMED,\"noblebank\"," + time(0) + ",20261214,\"Renamed [PLNOBLE00017] from getinoble to "
				+ "noblebank, overlaps [PLGETBK00012]\",\"Nothing to change in the data: quotes of [PLNOBLE00017] are in market noblebank, "
				+ "because getinoble is [PLGETBK00012].\""), logged(Kind.MARKET_RENAMED));
		assertEquals(List.of(), problems());
	}

	@Test
	void shouldWriteAllIndexRowsWithoutAdjusting() throws IOException {
		List<List<String>> rows = new ArrayList<>();
		for (int day = 0; day < 200; day++) {
			double value = 1000.0 + day;
			rows.add(List.of(date(day), "PL9999999425", "PLN", price(value), price(value), price(value), price(value), "0,00", "0",
					"0", day < 100 ? "0,00" : "1 234,56"));
		}
		writeRaw("indices", "WIG20TR", rows);

		build();

		List<String[]> quotes = quotes("indices", "wig20tr");
		assertEquals(200, quotes.size());
		assertEquals("1000.0000", quotes.getFirst()[4]);
		assertEquals("1199.0000", quotes.getLast()[4]);
		assertTrue(adjustments().isEmpty());
		assertEquals(List.of("INDEX,wig20tr,1,PL9999999425," + time(0) + "," + time(199) + ",WIG20TR"), instruments());
	}

	@Test
	void shouldRenameIndexWithNameOfStock() throws IOException {
		writeRaw("stocks", "WIGSTOCK", rows("PLWIGST00001", 0, 100, 10.0));
		writeRaw("indices", "WIG", rows("PL9999999995", 0, 100, 1000.0));
		tickers("PLWIGST00001,WIG");

		String report = build();

		assertEquals("10.0000", quotes("stocks", "wig").getFirst()[4]);
		assertEquals("1000.0000", quotes("indices", "wig_idx").getFirst()[4]);
		assertFalse(Files.exists(gpw.resolve("data/indices/wig.csv")));
		assertEquals(List.of(
				"INDEX,wig_idx,1,PL9999999995," + time(0) + "," + time(99) + ",WIG",
				"STOCK,wig,1,PLWIGST00001," + time(0) + "," + time(99) + ",WIGSTOCK"), instruments());
		String message = "Renamed [PL9999999995] from wig to wig_idx, same name as a stock";
		assertTrue(report.contains(message), report);
		assertEquals(List.of("WARNING,MARKET_RENAMED,\"wig_idx\"," + time(0) + ",20261214,\"" + message + "\",\"Nothing to change: this "
				+ "index is in market wig_idx, because wig is a stock.\""), logged(Kind.MARKET_RENAMED));
	}

	@Test
	void shouldKeepOldestSpellingOfNameDifferingOnlyInCaseOrEdgeSpaces() throws IOException {
		writeRaw("indices", "mWIG40dvp", rows("PL9999999029", 0, 199, 300.0));
		writeRaw("indices", "MWIG40DVP", rows("PL9999999029", 199, 200, 300.0));
		writeRaw("indices", "WIGTECHTR%C2%A0", rows("PL9999998583", 0, 199, 500.0));
		writeRaw("indices", "WIGTECHTR", rows("PL9999998583", 0, 200, 500.0));
		writeRaw("stocks", "MixedCo", rows("PLMIXED00011", 0, 100, 10.0));
		writeRaw("stocks", "MIXEDCO", rows("PLMIXED00011", 100, 200, 10.0));

		build();

		assertEquals(200, quotes("indices", "mwig40dvp").size());
		assertEquals(200, quotes("indices", "wigtechtr").size());
		assertEquals(List.of(
				"INDEX,mwig40dvp,1,PL9999999029," + time(0) + "," + time(199) + ",mWIG40dvp",
				"INDEX,wigtechtr,1,PL9999998583," + time(0) + "," + time(199) + ",WIGTECHTR",
				"STOCK,mixedco,1,PLMIXED00011," + time(0) + "," + time(199) + ",MixedCo"), instruments());
		assertFalse(Files.readString(gpw.resolve("data/events.csv")).contains("RENAME"));
	}

	@Test
	void shouldJoinIsinChangeWhenNamesDifferOnlyInCase() throws IOException {
		writeRaw("stocks", "Mol", rows("HU0000068952", 0, 150, 334.0));
		writeRaw("stocks", "MOL", rows("HU0000153937", 150, 300, 41.75));
		tickers("HU0000153937,MOL");

		String report = build();

		assertEquals(300, quotes("stocks", "mol").size());
		assertTrue(report.contains("Same company: HU0000068952 Mol -> HU0000153937 MOL"), report);
	}

	@Test
	void shouldKeepFractionalVolumeBeforeReverseSplit() throws IOException {
		List<List<String>> rows = new ArrayList<>();
		for (int day = 0; day < 300; day++) {
			rows.add(row("PLWISEN00011", day, day < 150 ? 0.25 : 5.0, 0.0, day < 150 ? 1 : 3));
		}
		writeRaw("stocks", "WISEENERG", rows);
		tickers("PLWISEN00011,WEN");

		build();

		List<String[]> quotes = quotes("stocks", "wen");
		assertEquals("5.0000", quotes.getFirst()[4]);
		assertEquals("0.05", quotes.getFirst()[5]);
		assertEquals("3", quotes.getLast()[5]);
	}

	@Test
	void shouldNotAdjustAfterMissingSessionAndReportIt() throws IOException {
		writeRaw("stocks", "FILLER", rows("PLFILLER0001", 0, 300, 1.0));
		writeRaw("stocks", "NEPTIS", rows("PLNEPTS00011", 0, 150, 125.0), rows("PLNEPTS00011", 151, 300, 117.0));
		tickers("PLNEPTS00011,YAN");

		build();

		assertTrue(adjustments().isEmpty());
		assertEquals("125.0000", quotes("stocks", "yan").getFirst()[4]);
		List<String> missing = Files.readAllLines(gpw.resolve("data/events.csv")).stream()
				.filter(line -> line.contains("MISSING_SESSION")).toList();
		assertEquals(1, missing.size(), missing.toString());
		assertTrue(missing.getFirst().startsWith("WARNING,MISSING_SESSION,\"yan\"," + time(150) + ","), missing.getFirst());
		assertTrue(missing.getFirst().contains("No session on " + START.plusDays(150) + " for PLNEPTS00011, next change not used for adjustment"),
				missing.getFirst());
		assertTrue(missing.getFirst().endsWith(",\"Nothing to change: GPW history has no row of PLNEPTS00011 on " + START.plusDays(150)
				+ ". The price change on " + START.plusDays(151) + " is not used as a split or dividend adjustment, so if one happened that "
				+ "day, earlier prices are not adjusted for it.\""), missing.getFirst());
	}

	@Test
	void shouldUpdateDataDirectoryInPlaceRemovingOnlyCsvFilesNotBuilt() throws IOException {
		writeRaw("stocks", "PKOBP", rows("PLPKO0000016", 0, 100, 30.0));
		for (int filler = 1; filler <= 8; filler++) {
			writeRaw("stocks", "FILLER" + filler, rows("PLFILL00000" + filler, 0, 100, 1.0));
		}
		build();
		Path stocks = gpw.resolve("data").resolve("stocks");
		Path git = Files.createDirectories(gpw.resolve("data/.git")).resolve("HEAD");
		Files.writeString(git, "ref: refs/heads/main\n");
		Files.writeString(gpw.resolve("data/notes.txt"), "notes");
		Files.writeString(stocks.resolve("old.txt"), "old");
		Files.writeString(stocks.resolve("stale.csv"), "time,open,high,low,close,volume\n");

		String report = build();

		assertTrue(Files.exists(git));
		assertTrue(Files.exists(gpw.resolve("data/notes.txt")));
		assertTrue(Files.exists(stocks.resolve("old.txt")));
		assertFalse(Files.exists(stocks.resolve("stale.csv")));
		assertFalse(Files.exists(gpw.resolve("data.tmp")));
		assertEquals(100, quotes("stocks", "pkobp").size());
		assertTrue(report.contains("1 removed"), report);
	}

	@Test
	void shouldRefuseToRemoveMoreThanTenPercentOfFilesInDirectory() throws IOException {
		writeRaw("stocks", "PKOBP", rows("PLPKO0000016", 0, 100, 30.0));
		build();
		Path data = gpw.resolve("data");
		Files.writeString(data.resolve("stocks/stale.csv"), "time,open,high,low,close,volume\n");
		Files.createDirectories(data.resolve("indicators"));
		Files.writeString(data.resolve("indicators/stale.csv"), "time,mv,pe,pb\n");
		GpwRawFiles.append(gpw.resolve("raw/stocks"), "PKOBP", List.of(row("PLPKO0000016", 100, 30.0, 0.0, 100)));
		ByteArrayOutputStream out = new ByteArrayOutputStream();

		IllegalStateException e = assertThrows(IllegalStateException.class,
				() -> GpwDataBuilder.build(gpw, new PrintStream(out, true, StandardCharsets.UTF_8), LocalDate.of(2026, 12, 14)));

		assertEquals("Build would remove 1 of 2 files in " + data.resolve("stocks") + ", 1 of 1 files in " + data.resolve("indicators")
				+ " (more than 10%), " + data + " not changed. If intended, delete these directories and run again", e.getMessage());
		assertTrue(out.toString(StandardCharsets.UTF_8).contains(e.getMessage()));
		assertTrue(Files.exists(data.resolve("stocks/stale.csv")));
		assertTrue(Files.exists(data.resolve("indicators/stale.csv")));
		assertEquals(100, quotes("stocks", "pkobp").size());
		assertFalse(Files.exists(gpw.resolve("data.tmp")));
	}

	@Test
	void shouldRewriteOnlyChangedFiles() throws IOException {
		writeRaw("stocks", "PKOBP", rows("PLPKO0000016", 0, 100, 30.0));
		writeRaw("stocks", "FILLER", rows("PLFILLER0001", 0, 100, 1.0));
		build();
		FileTime old = FileTime.fromMillis(0);
		Path pkobp = gpw.resolve("data/stocks/pkobp.csv");
		Path filler = gpw.resolve("data/stocks/filler.csv");
		Files.setLastModifiedTime(pkobp, old);
		Files.setLastModifiedTime(filler, old);
		GpwRawFiles.append(gpw.resolve("raw/stocks"), "PKOBP", List.of(row("PLPKO0000016", 100, 30.0, 0.0, 100)));

		String report = build();

		assertEquals(101, quotes("stocks", "pkobp").size());
		assertTrue(Files.getLastModifiedTime(pkobp).compareTo(old) > 0);
		assertEquals(old, Files.getLastModifiedTime(filler));
		assertTrue(report.contains("0 removed"), report);
	}

	private String build() throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		GpwDataBuilder.build(gpw, new PrintStream(out, true, StandardCharsets.UTF_8), LocalDate.of(2026, 12, 14));
		return out.toString(StandardCharsets.UTF_8);
	}

	@Test
	void shouldWriteIndicatorsAgreeingWithTheTableAtMonthEnd() throws IOException {
		List<List<String>> rows = new ArrayList<>(rows("PLPKO0000016", 0, 31, 10.0));
		rows.add(row("PLPKO0000016", 31, 2.0, 0.0, 100));
		rows.addAll(rows("PLPKO0000016", 32, 200, 2.0));
		writeRaw("stocks", "PKOBP", rows);
		tickers("PLPKO0000016,PKO");
		Files.createDirectories(gpw.resolve("raw/kap"));
		Files.writeString(gpw.resolve("raw/kap/201001.csv"), GpwRawFiles.KAP_HEADER + "\n1;;PKOBP;100;1000;250;1;400;8.0;2.5;---\n");
		Files.writeString(gpw.resolve("raw/kap/201002.csv"), GpwRawFiles.KAP_HEADER + "\n1;;PKOBP;500;1000;250;1;400;x;2.5;---\n");

		build();

		List<String> indicators = Files.readAllLines(gpw.resolve("data/indicators/pko.csv"));
		assertEquals("time,mv,pe,pb", indicators.getFirst());
		assertEquals(time(27) + ",1000.00,8.0000,2.5000", indicators.get(1));
		assertEquals(time(31) + ",1000.00,8.0000,2.5000", indicators.get(5));
		assertEquals(time(55) + ",1000.00,,2.5000", indicators.get(29));
		assertEquals(List.of("pko,1,PLPKO0000016," + time(31) + ",0.200000,5.000000,SPLIT,,SHARES,20261214"), adjustments());
	}

	@Test
	void shouldMoveAdjustmentsIntoDataKeepingDetectedDates() throws IOException {
		List<List<String>> rows = new ArrayList<>(rows("PLSHDVL00010", 0, 100, 10.0));
		rows.add(row("PLSHDVL00010", 100, 9.0, 0.0, 0));
		rows.addAll(rows("PLSHDVL00010", 101, 200, 9.0));
		writeRaw("stocks", "SOHODEV", rows);
		Files.writeString(gpw.resolve("adjustments.csv"), "ticker,segment,isin,date,factor,volume_factor,type,dividend,source,detected\n"
				+ "sohodev,1,PLSHDVL00010," + time(100) + ",0.900000,1.111111,DIVIDEND,1.0000,FACTOR,20250101\n");

		build();

		assertTrue(adjustments().getFirst().endsWith(",20250101"), adjustments().toString());
		assertFalse(Files.exists(gpw.resolve("adjustments.csv")));
		assertTrue(Files.exists(gpw.resolve("data/events.csv")));
	}

	@Test
	void shouldAddNewConnectRowsOnlyOfCompaniesQuotedOnTheMainMarket() throws IOException {
		writeRaw("stocks", "FILLER", rows("PLFILLER0001", 0, 60, 1.0));
		writeRaw("stocks", "MOVER", rows("PLMOVER00011", 30, 50, 12.0));
		writeRaw("newconnect/stocks", "MOVER", rows("PLMOVER00011", 10, 30, 12.0), List.of(row("PLMOVER00011", 30, 13.0, 0.0, 100)),
				rows("PLMOVER00011", 50, 60, 12.0));
		writeRaw("newconnect/stocks", "NCONLY", rows("PLNCONLY0011", 0, 60, 3.0));
		writeRaw("stocks", "LISTED", rows("PLLISTED0011", 0, 60, 7.0));
		writeRaw("newconnect/stocks", "LISTED", rows("PLLISTED0011", 0, 5, 7.0), rows("PLLISTED0011", 7, 20, 7.0));
		tickers("PLMOVER00011,MOV", "PLLISTED0011,LST");
		Files.createDirectories(gpw.resolve("raw/newconnect/indicators"));
		Files.writeString(gpw.resolve("raw/newconnect/indicators/" + time(15) + ".csv"), "Lp;Kod;Nazwa;Sektor;Liczba wyemitowanych akcji;"
				+ "Wartość rynkowa (mln zł);Wartość księgowa (mln zł);Raport finansowy Data;Raport finansowy Typ;C/WK;C/Z;"
				+ "Stopa dywidendy (%)\n1;PLMOVER00011;MOVER;650;1 000 000;12;5;2010-03-31;J;2,4;10;---\n"
				+ "2;PLNCONLY0011;NCONLY;650;1 000 000;3;5;2010-03-31;J;2,4;10;---\n");
		Files.writeString(gpw.resolve("raw/newconnect/missing.csv"), "date\n" + time(5) + "\n" + time(6) + "\n");

		String report = build();

		List<String[]> quotes = quotes("stocks", "mov");
		assertEquals(50, quotes.size());
		assertEquals(time(10), quotes.getFirst()[0]);
		assertEquals(time(59), quotes.getLast()[0]);
		assertEquals("12.0000", quotes.get(20)[4]);
		assertFalse(Files.exists(gpw.resolve("data/stocks/nconly.csv")));
		assertEquals(List.of("STOCK,lst,1,PLLISTED0011," + time(0) + "," + time(59) + ",LISTED",
				"STOCK,mov,1,PLMOVER00011," + time(10) + "," + time(59) + ",MOVER"), instrumentsWithoutFiller());
		assertEquals(60, quotes("stocks", "lst").size());
		String events = Files.readString(gpw.resolve("data/events.csv"));
		assertTrue(events.contains("INFO,NEW_COMPANY,\"mov\"," + time(10) + ","), events);
		assertTrue(events.contains("INFO,MOVED_TO_MAIN,\"mov\"," + time(30) + ",20261214,\"Moved from NewConnect to the main market\",\"\""),
				events);
		assertTrue(events.contains("INFO,MOVED_TO_NEWCONNECT,\"mov\"," + time(50) + ",20261214,"
				+ "\"Moved from the main market to NewConnect\",\"\""), events);
		assertEquals(List.of("INFO,MOVED_TO_MAIN,\"lst\"," + time(20) + ",20261214,\"Moved from NewConnect to the main market\",\"\""),
				events.lines().filter(line -> line.contains("\"lst\"") && line.contains("MOVED")).toList());
		assertEquals(List.of("WARNING,NEWCONNECT_MISSING,\"\"," + time(5) + ",20261214,\"No NewConnect file for 2 sessions: 2010-01-09, "
				+ "2010-01-10\",\"Nothing to change: newconnect.pl has no daily file for these sessions, so they have no NewConnect "
				+ "quotes.\""), logged(Kind.NEWCONNECT_MISSING));
		assertTrue(logged(Kind.RAW_PROBLEM).stream().anyMatch(line -> line.startsWith("ERROR,RAW_PROBLEM,\"\",,20261214,\"Different quotes of "
				+ "PLMOVER00011 on " + time(30))), logged(Kind.RAW_PROBLEM).toString());
		assertEquals(List.of(), problems());
		assertTrue(Files.readAllLines(gpw.resolve("data/indicators/mov.csv")).contains(time(15) + ",12.00,10.0000,2.4000"));
		assertTrue(report.contains("2 with NewConnect rows"), report);
	}

	private void tickers(String... lines) throws IOException {
		Files.writeString(gpw.resolve("tickers.csv"), "isin,ticker\n" + String.join("\n", lines) + "\n");
	}

	@SafeVarargs
	private void writeRaw(String type, String name, List<List<String>>... parts) throws IOException {
		List<List<String>> rows = new ArrayList<>();
		for (List<List<String>> part : parts) {
			rows.addAll(part);
		}
		GpwRawFiles.write(gpw.resolve("raw").resolve(type), name, rows);
	}

	private List<String[]> quotes(String type, String name) throws IOException {
		List<String> lines = Files.readAllLines(gpw.resolve("data").resolve(type).resolve(name + ".csv"));
		assertEquals("time,open,high,low,close,volume", lines.getFirst());
		return lines.subList(1, lines.size()).stream().map(line -> line.split(",")).toList();
	}

	private List<String> instruments() throws IOException {
		List<String> lines = Files.readAllLines(gpw.resolve("data").resolve("instruments.csv"));
		assertEquals("type,ticker,segment,isin,from,to,names", lines.getFirst());
		return lines.subList(1, lines.size());
	}

	private List<String> instrumentsWithoutFiller() throws IOException {
		return instruments().stream().filter(line -> !line.contains(",filler,")).toList();
	}

	private static String notJoined(int day) {
		return "Nothing to change: quotes from " + time(day) + " are a separate series, so earlier prices are not adjusted for this ISIN "
				+ "change.";
	}

	private List<String> logged(Kind... kinds) throws IOException {
		List<String> names = Arrays.stream(kinds).map(Kind::name).toList();
		List<String> lines = Files.readAllLines(gpw.resolve("data").resolve(GpwEventFile.FILE));
		assertEquals(GpwEventFile.HEADER, lines.getFirst());
		return lines.subList(1, lines.size()).stream().filter(line -> names.contains(line.split(",", 3)[1])).toList();
	}

	private List<String> problems() throws IOException {
		List<String> lines = Files.readAllLines(gpw.resolve("data").resolve(GpwEventFile.PROBLEMS_FILE));
		assertEquals(GpwEventFile.HEADER, lines.getFirst());
		return lines.subList(1, lines.size());
	}

	private List<String> adjustments() throws IOException {
		List<String> lines = Files.readAllLines(gpw.resolve("data/adjustments.csv"));
		assertEquals("ticker,segment,isin,date,factor,volume_factor,type,dividend,source,detected", lines.getFirst());
		return lines.subList(1, lines.size());
	}

	private static List<List<String>> twoIsins(String first, String second, int fromDay, int toDay) {
		List<List<String>> rows = new ArrayList<>();
		for (int day = fromDay; day < toDay; day++) {
			rows.add(row(first, day, 10.0, 0.0, 100));
			rows.add(row(second, day, 10.0, 0.0, 100));
		}
		return rows;
	}

	private static List<List<String>> rows(String isin, int fromDay, int toDay, double close) {
		List<List<String>> rows = new ArrayList<>();
		for (int day = fromDay; day < toDay; day++) {
			rows.add(row(isin, day, close, 0.0, 100));
		}
		return rows;
	}

	private static List<String> row(String isin, int day, double close, double change, long volume) {
		String price = price(close);
		return List.of(date(day), isin, "PLN", price, price, price, price, String.format(Locale.US, "%.2f", change).replace('.', ','),
				Long.toString(volume), volume > 0 ? "1" : "0", volume > 0 ? "1,00" : "0,00");
	}

	private static String price(double value) {
		return String.format(Locale.US, "%.4f", value).replace('.', ',');
	}

	private static String date(int day) {
		return START.plusDays(day).format(RAW_DATE);
	}

	private static String time(int day) {
		return START.plusDays(day).format(TIME);
	}
}
