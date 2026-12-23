package com.alphatica.alis.data.gpw.download;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpwRawFilesTest {

	private static final String HEADER = "Nazwa;Data sesji;Kod ISIN;Waluta;Kurs otwarcia;Kurs maksymalny;Kurs minimalny;"
			+ "Kurs zamknięcia;Zmiana kursu %;Wolumen obrotu (w szt.);Liczba transakcji;Wartość obrotu (w tys.)";
	private static final List<String> PKO_ROW = List.of("02-01-2026", "PLPKO0000016", "PLN", "85,1600", "88,7600", "85,1600",
			"87,9600", "3,29", "2 312 679", "13 451", "202 726,20");
	private static final List<String> MWIG_ROW = List.of("16-12-2026", "PL9999999029", "PLN", "343,7900", "343,7900", "343,7900",
			"343,7900", "0,00", "0", "0", "0,00");
	private static final String PKO_LINE = "PKOBP;02-01-2026;PLPKO0000016;PLN;85,1600;88,7600;85,1600;87,9600;3,29;2 312 679;"
			+ "13 451;202 726,20";

	@TempDir
	Path directory;

	@Test
	void shouldWriteCellTextsAsPublished() throws IOException {
		Path file = GpwRawFiles.write(directory, "PKOBP", List.of(PKO_ROW));

		assertEquals(directory.resolve("PKOBP.csv"), file);
		assertEquals(HEADER + "\n" + PKO_LINE + "\n", Files.readString(file, StandardCharsets.UTF_8));
		try (var files = Files.list(directory)) {
			assertEquals(List.of(file), files.toList());
		}
	}

	@Test
	void shouldReadWrittenRows() throws IOException {
		Path file = GpwRawFiles.write(directory, "PKOBP", List.of(PKO_ROW));
		List<GpwRawProblem> problems = new ArrayList<>();

		List<GpwRawRow> rows = GpwRawFiles.read(file, problems);

		assertEquals(List.of(new GpwRawRow("PKOBP", 20260102, "PLPKO0000016", "PLN", 85.16, 88.76, 85.16, 87.96, 3.29,
				2_312_679, 13_451, 202_726.2)), rows);
		assertTrue(problems.isEmpty());
	}

	@Test
	void shouldReadNegativeChangeAndSessionWithoutTurnover() throws IOException {
		Path file = writeLines("INDYGO", "INDYGO;04-05-2018;PLLSTIA00018;PLN;0,0000;0,0000;0,0000;0,2500;-56,90;0;0;0,00");
		List<GpwRawProblem> problems = new ArrayList<>();

		List<GpwRawRow> rows = GpwRawFiles.read(file, problems);

		assertEquals(List.of(new GpwRawRow("INDYGO", 20180504, "PLLSTIA00018", "PLN", 0, 0, 0, 0.25, -56.9, 0, 0, 0)), rows);
		assertTrue(problems.isEmpty());
	}

	@Test
	void shouldReportEachUnreadableLineAndSkipIt() throws IOException {
		assertProblem("PKOBP;02-01-2026;PLPKO0000016;PLN", "expected 12 fields, got 4");
		assertProblem(PKO_LINE + ";x", "expected 12 fields, got 13");
		assertProblem(PKO_LINE.replace("PKOBP;", "KGHM;"), "name 'KGHM' differs from file name 'PKOBP'");
		assertProblem(PKO_LINE.replace("02-01-2026", "2026-01-02"), "invalid date '2026-01-02'");
		assertProblem(PKO_LINE.replace("02-01-2026", "32-13-2026"), "invalid date '32-13-2026'");
		assertProblem(PKO_LINE.replace("02-01-2026", "00-00-0000"), "invalid date '00-00-0000'");
		assertProblem(PKO_LINE.replace("02-01-2026", "29-02-2025"), "invalid date '29-02-2025'");
		assertProblem(PKO_LINE.replace("PLPKO0000016", ""), "empty ISIN");
		assertProblem(PKO_LINE.replace("88,7600", "88.7600"), "invalid number '88.7600' in column 'Kurs maksymalny'");
		assertProblem(PKO_LINE.replace("13 451", ""), "invalid number '' in column 'Liczba transakcji'");
		assertProblem(PKO_LINE.replace("3,29", "-"), "invalid number '-' in column 'Zmiana kursu %'");
	}

	@Test
	void shouldAcceptLeapDay() throws IOException {
		Path file = writeLines("PKOBP", PKO_LINE.replace("02-01-2026", "29-02-2024"));

		assertEquals(List.of(20240229), GpwRawFiles.read(file, new ArrayList<>()).stream().map(GpwRawRow::time).toList());
	}

	@Test
	void shouldSkipRowsOutOfOrderAndRepeatedSessions() throws IOException {
		String first = PKO_LINE;
		String earlier = PKO_LINE.replace("02-01-2026", "31-12-2025");
		String repeated = PKO_LINE.replace("87,9600", "99,0000");
		String otherIsin = PKO_LINE.replace("PLPKO0000016", "PLPKO0000099");
		String next = PKO_LINE.replace("02-01-2026", "05-01-2026");
		Path file = writeLines("PKOBP", first, earlier, repeated, otherIsin, next);
		List<GpwRawProblem> problems = new ArrayList<>();

		List<GpwRawRow> rows = GpwRawFiles.read(file, problems);

		assertEquals(List.of(87.96, 87.96, 87.96), rows.stream().map(GpwRawRow::close).toList());
		assertEquals(List.of("PLPKO0000016", "PLPKO0000099", "PLPKO0000016"), rows.stream().map(GpwRawRow::isin).toList());
		assertEquals(List.of(
				new GpwRawProblem(file, 3, earlier, "date 20251231 before previous date 20260102"),
				new GpwRawProblem(file, 4, repeated, "duplicate date 20260102 for ISIN PLPKO0000016")), problems);
	}

	@Test
	void shouldSkipWholeFileWithUnexpectedHeader() throws IOException {
		Path file = Files.writeString(directory.resolve("PKOBP.csv"), "time,open,high,low,close,volume\n" + PKO_LINE + "\n");
		List<GpwRawProblem> problems = new ArrayList<>();

		assertTrue(GpwRawFiles.read(file, problems).isEmpty());
		assertEquals(List.of(new GpwRawProblem(file, 1, "time,open,high,low,close,volume", "unexpected header")), problems);
	}

	@Test
	void shouldReportEmptyFile() throws IOException {
		Path file = Files.writeString(directory.resolve("PKOBP.csv"), "");
		List<GpwRawProblem> problems = new ArrayList<>();

		assertTrue(GpwRawFiles.read(file, problems).isEmpty());
		assertEquals(List.of(new GpwRawProblem(file, 1, "", "unexpected header")), problems);
	}

	@Test
	void shouldRefuseCellsThatBreakTheFormat() {
		List<String> withSeparator = new ArrayList<>(PKO_ROW);
		withSeparator.set(2, "PL;N");
		List<String> withNewLine = new ArrayList<>(PKO_ROW);
		withNewLine.set(2, "PL\nN");

		assertThrows(IllegalArgumentException.class, () -> GpwRawFiles.write(directory, "PKOBP", List.of(withSeparator)));
		assertThrows(IllegalArgumentException.class, () -> GpwRawFiles.write(directory, "PKOBP", List.of(withNewLine)));
		assertThrows(IllegalArgumentException.class, () -> GpwRawFiles.write(directory, "PKOBP", List.of(PKO_ROW.subList(0, 10))));
		assertFalse(Files.exists(directory.resolve("PKOBP.csv")));
	}

	@Test
	void shouldAppendOnlyNewSessionsAndKeepExistingLines() throws IOException {
		Path file = writeLines("PKOBP", PKO_LINE, "PKOBP;broken");
		List<String> next = new ArrayList<>(PKO_ROW);
		next.set(0, "05-01-2026");

		assertEquals(1, GpwRawFiles.append(directory, "PKOBP", List.of(PKO_ROW, next)));
		assertEquals(0, GpwRawFiles.append(directory, "PKOBP", List.of(next)));

		assertEquals(HEADER + "\n" + PKO_LINE + "\nPKOBP;broken\n" + PKO_LINE.replace("02-01-2026", "05-01-2026") + "\n",
				Files.readString(file, StandardCharsets.UTF_8));
	}

	@Test
	void shouldCreateFileWhenAppendingToNewName() throws IOException {
		assertEquals(1, GpwRawFiles.append(directory, "PKOBP", List.of(PKO_ROW)));

		assertEquals(HEADER + "\n" + PKO_LINE + "\n", Files.readString(directory.resolve("PKOBP.csv"), StandardCharsets.UTF_8));
	}

	@Test
	void shouldAppendToExistingFileWhoseNameDiffersOnlyInCase() throws IOException {
		Path file = writeLines("mWIG40dvp", "mWIG40dvp;15-12-2026;PL9999999029;PLN;343,79;343,79;343,79;343,79;0,00;0;0;0,00");

		assertEquals(1, GpwRawFiles.append(directory, "MWIG40DVP", List.of(MWIG_ROW)));

		assertEquals(List.of(file), csvFiles());
		assertEquals("mWIG40dvp;16-12-2026;PL9999999029;PLN;343,7900;343,7900;343,7900;343,7900;0,00;0;0;0,00",
				Files.readAllLines(file, StandardCharsets.UTF_8).getLast());
		assertTrue(GpwRawFiles.read(file, new ArrayList<>()).stream().allMatch(row -> row.name().equals("mWIG40dvp")));
	}

	@Test
	void shouldAppendToOldestOfFilesWithSameName() throws IOException {
		Path oldest = writeLines("mWIG40dvp", "mWIG40dvp;14-12-2026;PL9999999029;PLN;343,79;343,79;343,79;343,79;0,00;0;0;0,00");
		writeLines("MWIG40DVP", "MWIG40DVP;15-12-2026;PL9999999029;PLN;343,79;343,79;343,79;343,79;0,00;0;0;0,00");

		GpwRawFiles.append(directory, "MWIG40DVP", List.of(MWIG_ROW));

		assertTrue(Files.readString(oldest, StandardCharsets.UTF_8).contains("mWIG40dvp;16-12-2026"));
		assertEquals(2, Files.readAllLines(directory.resolve("MWIG40DVP.csv"), StandardCharsets.UTF_8).size());
	}

	@Test
	void shouldPreferFileWithoutEdgeSpacesWhenBothStartTogether() throws IOException {
		writeLines("WIGTECHTR%C2%A0", "WIGTECHTR%C2%A0;21-06-2019;PL9999998583;PLN;1,00;1,00;1,00;1,00;0,00;0;0;0,00");
		Path plain = writeLines("WIGTECHTR", "WIGTECHTR;21-06-2019;PL9999998583;PLN;1,00;1,00;1,00;1,00;0,00;0;0;0,00");

		assertEquals("WIGTECHTR", GpwRawFileNames.existing(directory, "WIGTECHTR"));
		assertEquals("WIGTECHTR", GpwRawFileNames.existing(directory, "wigtechtr%C2%A0"));
		assertEquals("NEWCO", GpwRawFileNames.existing(directory, "NEWCO"));
		assertEquals(List.of(directory.resolve("WIGTECHTR%C2%A0.csv"), plain), csvFiles());
	}

	private List<Path> csvFiles() throws IOException {
		try (var files = Files.list(directory)) {
			return files.filter(path -> path.toString().endsWith(".csv")).sorted().toList();
		}
	}

	private void assertProblem(String line, String reason) throws IOException {
		Path file = writeLines("PKOBP", line, PKO_LINE.replace("02-01-2026", "05-01-2026"));
		List<GpwRawProblem> problems = new ArrayList<>();

		List<GpwRawRow> rows = GpwRawFiles.read(file, problems);

		assertEquals(List.of(20260105), rows.stream().map(GpwRawRow::time).toList(), line);
		assertEquals(List.of(new GpwRawProblem(file, 2, line, reason)), problems);
	}

	private Path writeLines(String name, String... lines) throws IOException {
		return Files.writeString(directory.resolve(name + ".csv"), HEADER + "\n" + String.join("\n", lines) + "\n",
				StandardCharsets.UTF_8);
	}
}
