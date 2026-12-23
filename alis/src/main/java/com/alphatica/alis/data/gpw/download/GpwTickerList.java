package com.alphatica.alis.data.gpw.download;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class GpwTickerList {

	public static final String FILE = "tickers.csv";
	static final String HEADER = "isin,ticker";

	public enum Change {
		ADDED, CHANGED, UNCHANGED
	}

	private final Path file;
	private final Map<String, String> tickers;

	private GpwTickerList(Path file, Map<String, String> tickers) {
		this.file = file;
		this.tickers = tickers;
	}

	public static GpwTickerList load(Path file) throws IOException {
		Map<String, String> tickers = new HashMap<>();
		if (Files.isRegularFile(file)) {
			List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
			if (lines.isEmpty() || !HEADER.equals(lines.getFirst())) {
				throw new IOException("Unexpected header in " + file);
			}
			for (int index = 1; index < lines.size(); index++) {
				addLine(tickers, lines.get(index), index + 1, file);
			}
		}
		return new GpwTickerList(file, tickers);
	}

	private static void addLine(Map<String, String> tickers, String line, int lineNumber, Path file) throws IOException {
		String[] fields = line.split(",", -1);
		if (fields.length != 2 || fields[0].isEmpty() || fields[1].isEmpty() || tickers.containsKey(fields[0])) {
			throw new IOException("Invalid line " + lineNumber + " in " + file + ": " + line);
		}
		tickers.put(fields[0], fields[1]);
	}

	public Optional<String> ticker(String isin) {
		return Optional.ofNullable(tickers.get(isin));
	}

	Map<String, String> entries() {
		return Collections.unmodifiableMap(tickers);
	}

	Change update(String isin, String ticker) throws IOException {
		if (isin.contains(",") || ticker.contains(",") || isin.isEmpty() || ticker.isEmpty()) {
			throw new IllegalArgumentException("Invalid entry: " + isin + "," + ticker);
		}
		String previous = tickers.get(isin);
		if (ticker.equals(previous)) {
			return Change.UNCHANGED;
		}
		Map<String, String> updated = new HashMap<>(tickers);
		updated.put(isin, ticker);
		write(updated);
		tickers.put(isin, ticker);
		return previous == null ? Change.ADDED : Change.CHANGED;
	}

	private void write(Map<String, String> entries) throws IOException {
		StringBuilder text = new StringBuilder(HEADER).append('\n');
		entries.entrySet().stream()
				.sorted(Map.Entry.<String, String>comparingByValue().thenComparing(Map.Entry.comparingByKey(Comparator.naturalOrder())))
				.forEach(entry -> text.append(entry.getKey()).append(',').append(entry.getValue()).append('\n'));
		Path temp = file.resolveSibling(file.getFileName() + ".tmp");
		Files.writeString(temp, text, StandardCharsets.UTF_8);
		Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}
}
