package com.alphatica.alis.data.gpw.load;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public record GpwInstrument(String type, String ticker, int segment, String isin, int from, int to, List<String> names) {

	private static final int FIELDS = 7;

	public boolean isStock() {
		return "STOCK".equals(type);
	}

	String lastName() {
		return names.getLast();
	}

	public static List<GpwInstrument> read(Path file) throws IOException {
		List<GpwInstrument> result = new ArrayList<>();
		for (String[] fields : lines(file)) {
			if (fields.length == FIELDS) {
				result.add(new GpwInstrument(fields[0], fields[1], Integer.parseInt(fields[2]), fields[3], Integer.parseInt(fields[4]),
						Integer.parseInt(fields[5]), List.of(fields[6].split("\\|"))));
			}
		}
		return result;
	}

	public static List<String[]> lines(Path file) throws IOException {
		if (!Files.isRegularFile(file)) {
			return List.of();
		}
		List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
		return lines.subList(Math.min(1, lines.size()), lines.size()).stream().map(line -> line.split(",", -1)).toList();
	}
}
