package com.alphatica.alis.data.gpw.load;

import com.alphatica.alis.data.market.Delisting;
import com.alphatica.alis.data.market.MarketName;
import com.alphatica.alis.data.time.Time;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DelistingLoaderTest {

	@Test
	void shouldParseValidEntriesWithoutProblems() {
		DelistingFile file = DelistingLoader.parseWithProblems(
				List.of("date,ticker,price", "20250430,hollywood,0.986", "20260505,vtl,0.0"));

		assertEquals(List.of(
				new Delisting(new MarketName("hollywood"), new Time(20250430), 0.986),
				new Delisting(new MarketName("vtl"), new Time(20260505), 0.0)), file.delistings());
		assertTrue(file.problems().isEmpty());
	}

	@Test
	void shouldIgnoreCommentsInWholeLinesAndAfterEntries() {
		DelistingFile file = DelistingLoader.parseWithProblems(
				List.of("date,ticker,price", "# wycofane bez danych", "20160614,duon,0.00 # brak danych", "  # wcięty komentarz"));

		assertEquals(List.of(new Delisting(new MarketName("duon"), new Time(20160614), 0.0)), file.delistings());
		assertTrue(file.problems().isEmpty());
	}

	@Test
	void shouldParseOnlyHeaderWithoutProblems() {
		DelistingFile file = DelistingLoader.parseWithProblems(List.of("date,ticker,price"));

		assertTrue(file.delistings().isEmpty());
		assertTrue(file.problems().isEmpty());
	}

	@Test
	void shouldNotCheckCalendarDate() {
		DelistingFile file = DelistingLoader.parseWithProblems(List.of("date,ticker,price", "20250230,hld,1.5"));

		assertEquals(List.of(new Delisting(new MarketName("hld"), new Time(20250230), 1.5)), file.delistings());
		assertTrue(file.problems().isEmpty());
	}

	@Test
	void shouldReportEachInvalidLineAndSkipIt() {
		assertProblem("20250430,hld,", "missing price");
		assertProblem("20250430,hld,  ", "missing price");
		assertProblem("20250430,hld,x", "invalid price 'x'");
		assertProblem("20250430,hld,-1.0", "invalid price '-1.0'");
		assertProblem("20250430,hld,NaN", "invalid price 'NaN'");
		assertProblem("20250430,hld,Infinity", "invalid price 'Infinity'");
		assertProblem("abc,hld,1.0", "invalid date 'abc'");
		assertProblem(",hld,1.0", "invalid date ''");
		assertProblem("20250430,,1.0", "empty ticker");
		assertProblem("20250430,hld", "expected 3 fields, got 2");
		assertProblem("20250430,hld,1.0,x", "expected 3 fields, got 4");
	}

	@Test
	void shouldKeepValidEntriesNextToProblems() {
		DelistingFile file = DelistingLoader.parseWithProblems(
				List.of("date,ticker,price", "20250430,hld,", "20260505,vtl,0.0", "20260601,abc,x"));

		assertEquals(List.of(new Delisting(new MarketName("vtl"), new Time(20260505), 0.0)), file.delistings());
		assertEquals(List.of(
				new DelistingProblem(2, "20250430,hld,", "missing price"),
				new DelistingProblem(4, "20260601,abc,x", "invalid price 'x'")), file.problems());
	}

	@Test
	void shouldSkipBlankLinesAndKeepFileLineNumbers() {
		DelistingFile file = DelistingLoader.parseWithProblems(
				List.of("date,ticker,price", "", "20250430,hld,0.986", "   ", "x"));

		assertEquals(List.of(new Delisting(new MarketName("hld"), new Time(20250430), 0.986)), file.delistings());
		assertEquals(List.of(new DelistingProblem(5, "x", "expected 3 fields, got 1")), file.problems());
	}

	@Test
	void shouldReturnNothingWithoutProblemsWhenFileIsMissing(@TempDir Path directory) {
		DelistingFile file = DelistingLoader.loadWithProblems(directory.resolve("delisted.csv"));

		assertTrue(file.delistings().isEmpty());
		assertTrue(file.problems().isEmpty());
	}

	@Test
	void shouldLoadFileWithProblems(@TempDir Path directory) throws IOException {
		Path path = Files.writeString(directory.resolve("delisted.csv"), "date,ticker,price\n20250430,hld,0.986\n20250501,rdn,\n");

		DelistingFile file = DelistingLoader.loadWithProblems(path);

		assertEquals(List.of(new Delisting(new MarketName("hld"), new Time(20250430), 0.986)), file.delistings());
		assertEquals(List.of(new DelistingProblem(3, "20250501,rdn,", "missing price")), file.problems());
	}

	private static void assertProblem(String line, String expectedReason) {
		DelistingFile file = DelistingLoader.parseWithProblems(List.of("date,ticker,price", line));

		assertTrue(file.delistings().isEmpty(), line);
		assertEquals(List.of(new DelistingProblem(2, line, expectedReason)), file.problems());
	}
}
