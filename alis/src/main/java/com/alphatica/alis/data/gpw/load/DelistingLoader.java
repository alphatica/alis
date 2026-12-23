package com.alphatica.alis.data.gpw.load;

import com.alphatica.alis.data.loader.DataProcessingException;
import com.alphatica.alis.data.market.Delisting;
import com.alphatica.alis.data.market.MarketName;
import com.alphatica.alis.data.time.Time;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static com.alphatica.alis.data.loader.DataProcessingException.Reason.LOAD_FAILED;

final class DelistingLoader {

	public static final String DELISTED_FILE = "delisted.csv";
	private static final char COMMENT = '#';

	private DelistingLoader() {
	}

	public static DelistingFile loadWithProblems(Path file) {
		if (!Files.isRegularFile(file)) {
			return new DelistingFile(List.of(), List.of());
		}
		return parseWithProblems(readLines(file));
	}

	static DelistingFile parseWithProblems(List<String> lines) {
		List<Delisting> delistings = new ArrayList<>(lines.size());
		List<DelistingProblem> problems = new ArrayList<>();
		for (int index = 1; index < lines.size(); index++) {
			String line = withoutComment(lines.get(index));
			if (line.isBlank()) {
				continue;
			}
			try {
				delistings.add(parseLine(line));
			} catch (IllegalArgumentException e) {
				problems.add(new DelistingProblem(index + 1, line, e.getMessage()));
			}
		}
		return new DelistingFile(delistings, problems);
	}

	private static List<String> readLines(Path file) {
		try {
			return Files.readAllLines(file);
		} catch (IOException e) {
			throw new DataProcessingException(LOAD_FAILED, e);
		}
	}

	static String withoutComment(String line) {
		int comment = line.indexOf(COMMENT);
		return comment < 0 ? line : line.substring(0, comment);
	}

	private static Delisting parseLine(String line) {
		String[] fields = line.split(",", -1);
		if (fields.length != 3) {
			throw new IllegalArgumentException("expected 3 fields, got " + fields.length);
		}
		String time = fields[0].trim();
		String name = fields[1].trim();
		String price = fields[2].trim();
		if (name.isEmpty()) {
			throw new IllegalArgumentException("empty ticker");
		}
		return new Delisting(new MarketName(name), new Time(parseTime(time)), parsePrice(price));
	}

	private static int parseTime(String time) {
		try {
			return Integer.parseInt(time);
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException("invalid date '" + time + "'", e);
		}
	}

	private static double parsePrice(String price) {
		if (price.isEmpty()) {
			throw new IllegalArgumentException("missing price");
		}
		double value;
		try {
			value = Double.parseDouble(price);
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException("invalid price '" + price + "'", e);
		}
		if (!Double.isFinite(value) || value < 0) {
			throw new IllegalArgumentException("invalid price '" + price + "'");
		}
		return value;
	}
}
