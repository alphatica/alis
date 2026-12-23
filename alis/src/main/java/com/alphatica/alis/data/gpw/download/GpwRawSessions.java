package com.alphatica.alis.data.gpw.download;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Stream;

final class GpwRawSessions {

	private static final char SEPARATOR = ';';

	private GpwRawSessions() {
	}

	static int lastBefore(Path directory, LocalDate day) throws IOException {
		int limit = Integer.parseInt(day.format(DateTimeFormatter.BASIC_ISO_DATE));
		int last = Integer.MIN_VALUE;
		List<Path> files;
		try (Stream<Path> paths = Files.list(directory)) {
			files = paths.filter(path -> path.toString().endsWith(GpwRawFiles.EXTENSION)).toList();
		}
		for (Path file : files) {
			List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
			for (int index = 1; index < lines.size(); index++) {
				int time = time(lines.get(index));
				if (time < limit && time > last) {
					last = time;
				}
			}
		}
		return last == Integer.MIN_VALUE ? Integer.parseInt(day.minusDays(1).format(DateTimeFormatter.BASIC_ISO_DATE)) : last;
	}

	static List<LocalDate> between(Path directory, int from, int to) throws IOException {
		TreeSet<Integer> sessions = new TreeSet<>();
		List<Path> files;
		try (Stream<Path> paths = Files.list(directory)) {
			files = paths.filter(path -> path.toString().endsWith(GpwRawFiles.EXTENSION)).toList();
		}
		for (Path file : files) {
			List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
			for (int index = 1; index < lines.size(); index++) {
				int time = time(lines.get(index));
				if (time >= from && time <= to) {
					sessions.add(time);
				}
			}
		}
		return sessions.stream().map(time -> LocalDate.parse(Integer.toString(time), DateTimeFormatter.BASIC_ISO_DATE)).toList();
	}

	private static int time(String line) {
		int first = line.indexOf(SEPARATOR);
		int second = first < 0 ? -1 : line.indexOf(SEPARATOR, first + 1);
		if (second < 0) {
			return Integer.MIN_VALUE;
		}
		try {
			return GpwNumbers.parseDate(line.substring(first + 1, second));
		} catch (IllegalArgumentException e) {
			return Integer.MIN_VALUE;
		}
	}
}
