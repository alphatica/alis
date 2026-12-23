package com.alphatica.alis.data.gpw.download;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

final class GpwRawFileNames {

	private static final String SEPARATOR = ";";

	private GpwRawFileNames() {
	}

	static String existing(Path directory, String instrument) throws IOException {
		if (!Files.isDirectory(directory)) {
			return instrument;
		}
		List<String> same;
		try (Stream<Path> files = Files.list(directory)) {
			same = files.map(path -> path.getFileName().toString())
					.filter(file -> file.endsWith(GpwRawFiles.EXTENSION))
					.map(file -> file.substring(0, file.length() - GpwRawFiles.EXTENSION.length()))
					.filter(name -> GpwInstrumentName.isSameName(name, instrument))
					.sorted()
					.toList();
		}
		if (same.size() <= 1) {
			return same.isEmpty() ? instrument : same.getFirst();
		}
		Map<String, Integer> firstSessions = new HashMap<>();
		for (String name : same) {
			firstSessions.put(name, firstSession(directory.resolve(name + GpwRawFiles.EXTENSION)));
		}
		return same.stream()
				.min(Comparator.comparingInt((String name) -> firstSessions.get(name))
						.thenComparing(name -> !new GpwInstrumentName(name).trimmed().encoded().equals(name)))
				.orElseThrow();
	}

	private static int firstSession(Path file) throws IOException {
		try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			reader.readLine();
			String line = reader.readLine();
			String[] fields = line == null ? new String[0] : line.split(SEPARATOR, -1);
			return fields.length > 1 ? GpwNumbers.parseDate(fields[1]) : Integer.MAX_VALUE;
		} catch (IllegalArgumentException e) {
			return Integer.MAX_VALUE;
		}
	}
}
