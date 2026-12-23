package com.alphatica.alis.data.gpw.load;

import com.alphatica.alis.data.time.Time;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class GpwEventFile {

	public static final String FILE = "events.csv";
	public static final String PROBLEMS_FILE = "problems.csv";
	public static final String HEADER = "severity,kind,ticker,date,detected,description,help";
	static final String OLD_HEADER = "severity,kind,ticker,date,description,help";
	private static final int FIELDS = 7;
	private static final int OLD_FIELDS = 6;

	private GpwEventFile() {
	}

	public static void write(Path file, List<GpwEvent> events) throws IOException {
		StringBuilder text = new StringBuilder(HEADER).append('\n');
		for (GpwEvent event : events) {
			text.append(event.severity()).append(',')
					.append(event.kind()).append(',')
					.append(quoted(event.ticker())).append(',')
					.append(date(event.time())).append(',')
					.append(date(event.detected())).append(',')
					.append(quoted(event.description())).append(',')
					.append(quoted(event.help())).append('\n');
		}
		Files.writeString(file, text, StandardCharsets.UTF_8);
	}

	static List<GpwEvent> read(Path file) throws IOException {
		List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
		boolean old = isOld(lines);
		if (!old && (lines.isEmpty() || !HEADER.equals(lines.getFirst()))) {
			throw new IOException("Unexpected header in " + file);
		}
		List<GpwEvent> events = new ArrayList<>(lines.size());
		for (int index = 1; index < lines.size(); index++) {
			events.add(event(checkedFields(lines.get(index), old, file, index + 1)));
		}
		return events;
	}

	private static List<String> checkedFields(String line, boolean old, Path file, int number) throws IOException {
		List<String> fields = fields(line);
		int expected = old ? OLD_FIELDS : FIELDS;
		if (fields.size() != expected) {
			throw new IOException(file + " line " + number + ": expected " + expected + " fields, got " + fields.size());
		}
		if (old) {
			fields.add(4, "");
		}
		return fields;
	}

	private static boolean isOld(List<String> lines) {
		return !lines.isEmpty() && OLD_HEADER.equals(lines.getFirst());
	}

	private static GpwEvent event(List<String> fields) {
		return new GpwEvent(GpwEvent.Severity.valueOf(fields.get(0)), GpwEvent.Kind.valueOf(fields.get(1)), fields.get(2),
				time(fields.get(3)), time(fields.get(4)), fields.get(5), fields.get(6), false);
	}

	public static List<GpwEvent> readLog(Path file) throws IOException {
		if (!Files.isRegularFile(file)) {
			return List.of();
		}
		if (isOld(Files.readAllLines(file, StandardCharsets.UTF_8))) {
			return List.of();
		}
		return read(file);
	}

	private static String date(Time time) {
		return time == null ? "" : Integer.toString(time.time());
	}

	private static Time time(String text) {
		return text.isEmpty() ? null : new Time(Integer.parseInt(text));
	}

	private static String quoted(String text) {
		return '"' + text.replace("\"", "\"\"") + '"';
	}

	static List<String> fields(String line) {
		List<String> fields = new ArrayList<>(FIELDS);
		StringBuilder field = new StringBuilder();
		boolean inQuotes = false;
		for (int index = 0; index < line.length(); index++) {
			char c = line.charAt(index);
			if (inQuotes && c == '"' && index + 1 < line.length() && line.charAt(index + 1) == '"') {
				field.append('"');
				index++;
			} else if (c == '"') {
				inQuotes = !inQuotes;
			} else if (c == ',' && !inQuotes) {
				fields.add(field.toString());
				field.setLength(0);
			} else {
				field.append(c);
			}
		}
		fields.add(field.toString());
		return fields;
	}
}
