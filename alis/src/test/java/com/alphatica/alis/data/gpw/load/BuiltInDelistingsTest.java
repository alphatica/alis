package com.alphatica.alis.data.gpw.load;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuiltInDelistingsTest {

	private static final String HEADER = "date,ticker,price";

	@TempDir
	Path directory;

	private final ByteArrayOutputStream output = new ByteArrayOutputStream();
	private final PrintStream out = new PrintStream(output, true, UTF_8);

	@Test
	void builtInFileShouldLoadWithoutProblems() {
		List<String> builtIn = BuiltInDelistings.builtIn();
		DelistingFile file = DelistingLoader.parseWithProblems(builtIn);

		assertEquals(HEADER, builtIn.getFirst());
		assertEquals(builtIn.size() - 1, file.delistings().size());
		assertTrue(file.problems().isEmpty());
	}

	@Test
	void shouldCreateMissingFileWithAllBuiltInLines() throws IOException {
		BuiltInDelistings.addMissing(directory.resolve("gpw"), out);

		List<String> builtIn = BuiltInDelistings.builtIn();
		assertEquals(builtIn, Files.readAllLines(file(), UTF_8));
		assertEquals("Created " + file() + " with " + (builtIn.size() - 1) + " built-in delistings" + System.lineSeparator(),
				output.toString(UTF_8));
	}

	@Test
	void shouldAddBuiltInLineRemovedFromFile() throws IOException {
		List<String> builtIn = BuiltInDelistings.builtIn();
		List<String> withoutOne = new ArrayList<>(builtIn);
		withoutOne.removeLast();
		Files.createDirectories(file().getParent());
		Files.write(file(), withoutOne, UTF_8);

		BuiltInDelistings.addMissing(directory.resolve("gpw"), out);

		assertEquals(builtIn, Files.readAllLines(file(), UTF_8));
		assertEquals("Added 1 built-in delisting to " + file() + System.lineSeparator(), output.toString(UTF_8));
	}

	@Test
	void shouldNotRewriteFileWithAllBuiltInEntries() throws IOException {
		List<String> lines = new ArrayList<>(BuiltInDelistings.builtIn());
		lines.add("20991231,own,1.00 # dopisane przez użytkownika");
		Files.createDirectories(file().getParent());
		Files.write(file(), lines, UTF_8);
		FileTime old = FileTime.fromMillis(1_000_000_000_000L);
		Files.setLastModifiedTime(file(), old);

		BuiltInDelistings.addMissing(directory.resolve("gpw"), out);

		assertEquals(old, Files.getLastModifiedTime(file()));
		assertEquals(lines, Files.readAllLines(file(), UTF_8));
		assertEquals("", output.toString(UTF_8));
	}

	@Test
	void shouldRejectFileThatIsNotUtf8() throws IOException {
		Files.createDirectories(file().getParent());
		Files.write(file(), new byte[]{'d', ',', (byte) 0xC3, (byte) 0x28});

		IOException exception = assertThrows(IOException.class, () -> BuiltInDelistings.addMissing(directory.resolve("gpw"), out));

		assertEquals(file() + ": not a UTF-8 text file", exception.getMessage());
	}

	@Test
	void shouldInsertMissingLinesBeforeFirstLaterDate() {
		List<String> merged = BuiltInDelistings.merge(
				List.of(HEADER, "20200101,a,1", "20220101,c,3"),
				List.of(HEADER, "20190101,z,0.00", "20200101,a,1", "20210101,b,2", "20220101,c,3", "20230101,d,4"));

		assertEquals(List.of(HEADER, "20190101,z,0.00", "20200101,a,1", "20210101,b,2", "20220101,c,3", "20230101,d,4"), merged);
	}

	@Test
	void shouldInsertAfterLinesOfTheSameDate() {
		List<String> merged = BuiltInDelistings.merge(
				List.of(HEADER, "20200101,a,1", "20200101,b,2", "20200102,c,3"),
				List.of(HEADER, "20200101,x,9"));

		assertEquals(List.of(HEADER, "20200101,a,1", "20200101,b,2", "20200101,x,9", "20200102,c,3"), merged);
	}

	@Test
	void userLineWithTheSameDateAndTickerShouldWin() {
		List<String> lines = List.of(HEADER, "20200101,a,5.00 # cena od użytkownika");

		assertEquals(lines, BuiltInDelistings.merge(lines, List.of(HEADER, "20200101,a,1.00 # wbudowana")));
	}

	@Test
	void userLineWithInvalidPriceShouldCountAsPresent() {
		List<String> lines = List.of(HEADER, "20200101,a,", "20200102, b ");

		assertEquals(lines, BuiltInDelistings.merge(lines, List.of(HEADER, "20200101,a,1.00", "20200102,b,2.00")));
	}

	@Test
	void shouldAddBuiltInLineWhenUserChangedItsDateOrTicker() {
		List<String> merged = BuiltInDelistings.merge(
				List.of(HEADER, "20200102,a,1", "20200101,bb,2"),
				List.of(HEADER, "20200101,a,1", "20200101,b,2"));

		assertEquals(List.of(HEADER, "20200101,a,1", "20200101,b,2", "20200102,a,1", "20200101,bb,2"), merged);
	}

	@Test
	void shouldKeepCommentsInvalidLinesAndUserOrder() {
		List<String> merged = BuiltInDelistings.merge(
				List.of(HEADER, "# uwagi", "20230101,x,1", "zła linia", "", "20190101,y,2"),
				List.of(HEADER, "# wbudowany komentarz", "20210101,b,2"));

		assertEquals(List.of(HEADER, "# uwagi", "20210101,b,2", "20230101,x,1", "zła linia", "", "20190101,y,2"), merged);
	}

	@Test
	void shouldAppendWhenNoLaterDate() {
		List<String> merged = BuiltInDelistings.merge(
				List.of(HEADER, "20200101,a,1"),
				List.of(HEADER, "20240101,b,2", "20250101,c,3"));

		assertEquals(List.of(HEADER, "20200101,a,1", "20240101,b,2", "20250101,c,3"), merged);
	}

	@Test
	void emptyFileShouldGetAllBuiltInLines() {
		List<String> builtIn = List.of(HEADER, "20200101,a,1");

		assertEquals(builtIn, BuiltInDelistings.merge(List.of(), builtIn));
	}

	@Test
	void headerOnlyFileShouldGetBuiltInEntriesInOrder() {
		List<String> merged = BuiltInDelistings.merge(List.of(HEADER), List.of(HEADER, "20200101,a,1", "20210101,b,2"));

		assertEquals(List.of(HEADER, "20200101,a,1", "20210101,b,2"), merged);
	}

	private Path file() {
		return directory.resolve("gpw").resolve(DelistingLoader.DELISTED_FILE);
	}
}
