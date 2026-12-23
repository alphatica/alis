package com.alphatica.alis.data.gpw.download;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class GpwRawFiles {

	private static final Logger LOG = LogManager.getLogger(GpwRawFiles.class);
	public static final String EXTENSION = ".csv";
	static final List<String> PAGE_COLUMNS = List.of(
			"Data sesji", "Kod ISIN", "Waluta", "Kurs otwarcia", "Kurs maksymalny", "Kurs minimalny", "Kurs zamknięcia",
			"Zmiana kursu %", "Wolumen obrotu (w szt.)", "Liczba transakcji", "Wartość obrotu (w tys.)");
	public static final String HEADER = "Nazwa;" + String.join(";", PAGE_COLUMNS);
	public static final String KAP_DIRECTORY = "kap";
	public static final String INDICATORS_DIRECTORY = "indicators";
	public static final String KAP_HEADER = "Lp;ISIN;Nazwa;Liczba akcji (mln);Kapitalizacja (mln zł);Kapitalizacja (mln EUR);Udział (%);"
			+ "Wartość księgowa (mln zł);C/Z;C/WK;Stopa dywidendy (%)";

	private static final String SEPARATOR = ";";
	private static final int FIELDS = PAGE_COLUMNS.size() + 1;

	private GpwRawFiles() {
	}

	public static Path write(Path directory, String name, List<List<String>> rows) throws IOException {
		StringBuilder text = new StringBuilder(HEADER).append('\n');
		for (List<String> cells : rows) {
			text.append(line(name, cells)).append('\n');
		}
		return replace(directory, name, text);
	}

	public static int append(Path directory, String instrument, List<List<String>> rows) throws IOException {
		String name = GpwRawFileNames.existing(directory, instrument);
		Path file = directory.resolve(name + EXTENSION);
		StringBuilder text = new StringBuilder();
		Set<String> sessions = new HashSet<>();
		if (Files.exists(file)) {
			List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
			for (String line : lines) {
				text.append(line).append('\n');
				String[] fields = line.split(SEPARATOR, -1);
				if (fields.length > 2) {
					sessions.add(fields[1] + SEPARATOR + fields[2]);
				}
			}
		} else {
			text.append(HEADER).append('\n');
		}
		int added = 0;
		for (List<String> cells : rows) {
			if (sessions.add(cells.get(0) + SEPARATOR + cells.get(1))) {
				text.append(line(name, cells)).append('\n');
				added++;
			}
		}
		if (added > 0) {
			replace(directory, name, text);
		}
		return added;
	}

	private static String line(String name, List<String> cells) {
		if (cells.size() != PAGE_COLUMNS.size()) {
			throw new IllegalArgumentException("Expected " + PAGE_COLUMNS.size() + " cells, got " + cells);
		}
		StringBuilder line = new StringBuilder(name);
		for (String cell : cells) {
			if (cell.contains(SEPARATOR) || cell.indexOf('\n') >= 0 || cell.indexOf('\r') >= 0) {
				throw new IllegalArgumentException("Cell cannot be written to a raw file: '" + cell + "'");
			}
			line.append(SEPARATOR).append(cell);
		}
		return line.toString();
	}

	static Path replace(Path directory, String name, CharSequence text) throws IOException {
		Files.createDirectories(directory);
		Path file = directory.resolve(name + EXTENSION);
		Path temp = directory.resolve(name + EXTENSION + ".tmp");
		Files.writeString(temp, text, StandardCharsets.UTF_8);
		Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		return file;
	}

	public static List<GpwRawRow> read(Path file, List<GpwRawProblem> problems) throws IOException {
		int before = problems.size();
		List<GpwRawRow> rows = readRows(file, problems);
		problems.subList(before, problems.size()).forEach(problem -> LOG.warn("Raw problem {} line {}: {}: {}", problem.file(),
				problem.line(), problem.reason(), problem.text()));
		return rows;
	}

	private static List<GpwRawRow> readRows(Path file, List<GpwRawProblem> problems) throws IOException {
		List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
		if (lines.isEmpty() || !HEADER.equals(lines.getFirst())) {
			problems.add(new GpwRawProblem(file, 1, lines.isEmpty() ? "" : lines.getFirst(), "unexpected header"));
			return List.of();
		}
		String fileName = file.getFileName().toString();
		String expectedName = fileName.endsWith(EXTENSION) ? fileName.substring(0, fileName.length() - EXTENSION.length()) : fileName;
		List<GpwRawRow> rows = new ArrayList<>();
		Set<String> sessions = new HashSet<>();
		int previousTime = Integer.MIN_VALUE;
		for (int index = 1; index < lines.size(); index++) {
			String line = lines.get(index);
			GpwRawRow row;
			try {
				row = parse(line, expectedName);
			} catch (IllegalArgumentException e) {
				problems.add(new GpwRawProblem(file, index + 1, line, e.getMessage()));
				continue;
			}
			if (row.time() < previousTime) {
				problems.add(new GpwRawProblem(file, index + 1, line, "date " + row.time() + " before previous date " + previousTime));
			} else if (!sessions.add(row.time() + SEPARATOR + row.isin())) {
				problems.add(new GpwRawProblem(file, index + 1, line, "duplicate date " + row.time() + " for ISIN " + row.isin()));
			} else {
				rows.add(row);
				previousTime = row.time();
			}
		}
		return rows;
	}

	static int parseDate(String text) {
		return GpwNumbers.parseDate(text);
	}

	private static GpwRawRow parse(String line, String expectedName) {
		String[] fields = line.split(SEPARATOR, -1);
		if (fields.length != FIELDS) {
			throw new IllegalArgumentException("expected " + FIELDS + " fields, got " + fields.length);
		}
		if (!fields[0].equals(expectedName)) {
			throw new IllegalArgumentException("name '" + fields[0] + "' differs from file name '" + expectedName + "'");
		}
		int time = parseDate(fields[1]);
		if (fields[2].isEmpty()) {
			throw new IllegalArgumentException("empty ISIN");
		}
		return new GpwRawRow(fields[0], time, fields[2], fields[3], number(fields, 4), number(fields, 5), number(fields, 6),
				number(fields, 7), number(fields, 8), number(fields, 9), number(fields, 10), number(fields, 11));
	}

	private static double number(String[] fields, int index) {
		double value = GpwNumbers.parseNumber(fields[index]);
		if (Double.isNaN(value)) {
			throw new IllegalArgumentException("invalid number '" + fields[index] + "' in column '" + PAGE_COLUMNS.get(index - 1) + "'");
		}
		return value;
	}
}
