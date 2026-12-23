package com.alphatica.alis.data.gpw.download;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeSet;

public final class GpwNewConnectRaw {

	public static final String DIRECTORY = "newconnect";
	public static final String STOCKS = "stocks";
	public static final String INDICATORS = "indicators";
	public static final String MISSING_FILE = "missing.csv";
	static final String MISSING_HEADER = "date";
	private static final String RAW = "raw";
	private static final String TEMP_SUFFIX = ".tmp";

	private GpwNewConnectRaw() {
	}

	public static Path directory(Path gpwDirectory) {
		return gpwDirectory.resolve(RAW).resolve(DIRECTORY);
	}

	static Path tempDirectory(Path gpwDirectory) {
		return gpwDirectory.resolve(RAW).resolve(DIRECTORY + TEMP_SUFFIX);
	}

	static boolean exists(Path gpwDirectory) {
		return Files.isDirectory(directory(gpwDirectory));
	}

	static int write(Path newConnect, SortedMap<LocalDate, GpwNewConnectDay.Day> days) throws IOException {
		Map<String, List<List<String>>> byName = new LinkedHashMap<>();
		for (Map.Entry<LocalDate, GpwNewConnectDay.Day> day : days.entrySet()) {
			day.getValue().quotes().forEach(line -> byName.computeIfAbsent(line.name(), ignored -> new ArrayList<>()).add(line.cells()));
			writeIndicators(newConnect.resolve(INDICATORS), day.getKey(), day.getValue().indicators());
		}
		int added = 0;
		for (Map.Entry<String, List<List<String>>> entry : byName.entrySet()) {
			added += GpwRawFiles.append(newConnect.resolve(STOCKS), entry.getKey(), entry.getValue());
		}
		return added;
	}

	private static void writeIndicators(Path directory, LocalDate day, List<List<String>> rows) throws IOException {
		StringBuilder text = new StringBuilder(GpwNewConnectDay.INDICATORS_HEADER).append('\n');
		for (List<String> row : rows) {
			for (String cell : row) {
				if (cell.indexOf(';') >= 0 || cell.indexOf('\n') >= 0 || cell.indexOf('\r') >= 0) {
					throw new IOException("Cell cannot be written to a raw file: '" + cell + "'");
				}
			}
			text.append(String.join(";", row)).append('\n');
		}
		GpwRawFiles.replace(directory, day.format(DateTimeFormatter.BASIC_ISO_DATE), text);
	}

	static void addMissing(Path newConnect, Collection<Integer> sessions) throws IOException {
		TreeSet<Integer> all = new TreeSet<>(missing(newConnect));
		if (!all.addAll(sessions) && Files.exists(newConnect.resolve(MISSING_FILE))) {
			return;
		}
		StringBuilder text = new StringBuilder(MISSING_HEADER).append('\n');
		all.forEach(session -> text.append(session).append('\n'));
		Files.createDirectories(newConnect);
		Path temp = newConnect.resolve(MISSING_FILE + TEMP_SUFFIX);
		Files.writeString(temp, text, StandardCharsets.UTF_8);
		Files.move(temp, newConnect.resolve(MISSING_FILE), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	public static List<Integer> missing(Path newConnect) throws IOException {
		Path file = newConnect.resolve(MISSING_FILE);
		if (!Files.isRegularFile(file)) {
			return List.of();
		}
		List<Integer> sessions = new ArrayList<>();
		List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
		for (String line : lines.subList(Math.min(1, lines.size()), lines.size())) {
			if (!line.isBlank()) {
				sessions.add(Integer.parseInt(line.strip()));
			}
		}
		return sessions;
	}

	static void publish(Path gpwDirectory) throws IOException {
		Path target = directory(gpwDirectory);
		GpwFullDownload.deleteRecursively(target);
		Files.move(tempDirectory(gpwDirectory), target, StandardCopyOption.ATOMIC_MOVE);
	}
}
