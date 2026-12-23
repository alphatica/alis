package com.alphatica.alis.data.gpw.load;

import com.alphatica.alis.data.market.MarketName;
import com.alphatica.alis.data.market.MarketType;
import com.alphatica.alis.data.time.Time;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

final class GpwSegments {

	static final String HEADER = "type,ticker,segment,isin,from,to,names";
	private static final int FIELDS = 7;

	private final Map<String, TreeMap<Integer, Range>> segments;

	private GpwSegments(Map<String, TreeMap<Integer, Range>> segments) {
		this.segments = segments;
	}

	static GpwSegments read(Path file, List<String> problems) throws IOException {
		Map<String, TreeMap<Integer, Range>> segments = new HashMap<>();
		if (!Files.isRegularFile(file)) {
			problems.add(file.getFileName() + " not found, every file is loaded as one segment");
			return new GpwSegments(segments);
		}
		List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
		if (lines.isEmpty() || !HEADER.equals(lines.getFirst())) {
			problems.add(file.getFileName() + ": unexpected header, every file is loaded as one segment");
			return new GpwSegments(segments);
		}
		for (int index = 1; index < lines.size(); index++) {
			try {
				add(segments, lines.get(index));
			} catch (IllegalArgumentException e) {
				problems.add(file.getFileName() + " line " + (index + 1) + ": " + e.getMessage() + ": " + lines.get(index));
			}
		}
		return new GpwSegments(segments);
	}

	List<Range> of(MarketType type, MarketName name) {
		TreeMap<Integer, Range> found = segments.get(key(type.name(), name.toString()));
		return found == null ? List.of() : List.copyOf(found.values());
	}

	List<String> endingOn(MarketType type, Time time) {
		String prefix = type.name() + ":";
		return segments.entrySet().stream()
				.filter(entry -> entry.getKey().startsWith(prefix)
						&& entry.getValue().values().stream().anyMatch(range -> range.to().equals(time)))
				.map(entry -> entry.getKey().substring(prefix.length()))
				.sorted()
				.toList();
	}

	private static void add(Map<String, TreeMap<Integer, Range>> segments, String line) {
		String[] fields = line.split(",", -1);
		if (fields.length != FIELDS) {
			throw new IllegalArgumentException("expected " + FIELDS + " fields, got " + fields.length);
		}
		int segment = Integer.parseInt(fields[2]);
		Range range = new Range(new Time(Integer.parseInt(fields[4])), new Time(Integer.parseInt(fields[5])));
		segments.computeIfAbsent(key(fields[0], fields[1]), ignored -> new TreeMap<>()).merge(segment, range, Range::span);
	}

	private static String key(String type, String ticker) {
		return type + ":" + ticker;
	}

	record Range(Time from, Time to) {
		Range span(Range other) {
			return new Range(from.isBefore(other.from) ? from : other.from, to.isAfter(other.to) ? to : other.to);
		}

		boolean contains(Time time) {
			return !time.isBefore(from) && !time.isAfter(to);
		}
	}
}
