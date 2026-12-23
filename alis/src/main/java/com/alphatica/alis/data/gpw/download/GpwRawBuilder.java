package com.alphatica.alis.data.gpw.download;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

final class GpwRawBuilder {

	private static final int FROM = 20050101;
	private static final String RAW_DIRECTORY = "raw";
	private static final List<GpwInstrumentType> TYPES = List.of(GpwInstrumentType.STOCK, GpwInstrumentType.INDEX);

	private GpwRawBuilder() {
	}

	public static void main(String[] args) throws IOException {
		Path gpwDirectory = args.length > 1 ? Path.of(args[1]) : GpwFullDownload.DEFAULT_DIRECTORY;
		Path cacheDirectory = args.length > 0 ? Path.of(args[0]) : GpwPageCache.latest(gpwDirectory);
		build(cacheDirectory, gpwDirectory, (stage, done, total, secondsLeft) -> {
		}, System.out);
	}

	public static boolean build(Path cacheDirectory, Path gpwDirectory, GpwProgress progress, PrintStream out) throws IOException {
		Path raw = gpwDirectory.resolve(RAW_DIRECTORY);
		if (Files.exists(raw)) {
			out.printf("%s already exists, nothing changed%n", raw);
			return false;
		}
		out.printf("Cache: %s%nRaw:   %s%n", cacheDirectory, raw);
		GpwPageCache cache = new GpwPageCache(cacheDirectory);
		GpwPageParser parser = new GpwPageParser();
		List<Path> written = new ArrayList<>();
		Map<GpwInstrumentType, List<GpwInstrumentName>> names = new EnumMap<>(GpwInstrumentType.class);
		for (GpwInstrumentType type : TYPES) {
			names.put(type, cache.instrumentNames(type));
		}
		int total = names.values().stream().mapToInt(List::size).sum();
		int done = 0;
		progress.report(GpwStage.RAW, done, total, -1);
		for (GpwInstrumentType type : TYPES) {
			Path directory = raw.resolve(type == GpwInstrumentType.INDEX ? "indices" : "stocks");
			int pages = 0;
			int files = 0;
			long rows = 0;
			for (GpwInstrumentName name : names.get(type)) {
				pages++;
				progress.file(gpwDirectory.relativize(directory.resolve(name.encoded() + GpwRawFiles.EXTENSION)).toString());
				List<List<String>> cells = rowsFrom(name, parser, cache.read(GpwPageCache.instrumentKey(type, name)));
				if (!cells.isEmpty()) {
					written.add(GpwRawFiles.write(directory, name.encoded(), cells));
					files++;
					rows += cells.size();
				}
				done++;
				progress.report(GpwStage.RAW, done, total, -1);
			}
			out.printf("%s: %d pages, %d files, %d rows, %d pages without rows from %d%n",
					directory, pages, files, rows, pages - files, FROM);
		}
		List<GpwRawProblem> problems = new ArrayList<>();
		long rowsRead = 0;
		for (Path file : written) {
			rowsRead += GpwRawFiles.read(file, problems).size();
		}
		out.printf("Read back: %d files, %d rows, %d problems%n", written.size(), rowsRead, problems.size());
		for (GpwRawProblem problem : problems) {
			out.printf("  %s:%d %s: %s%n", problem.file(), problem.line(), problem.reason(), problem.text());
		}
		return true;
	}

	private static List<List<String>> rowsFrom(GpwInstrumentName name, GpwPageParser parser, byte[] page) {
		List<String> headers = parser.headers(page);
		if (headers.isEmpty()) {
			return List.of();
		}
		if (!headers.equals(GpwRawFiles.PAGE_COLUMNS)) {
			throw new IllegalStateException("Unexpected columns on page " + name + ": " + headers);
		}
		List<List<String>> rows = new ArrayList<>();
		for (List<String> cells : parser.cellTexts(page)) {
			if (cells.size() != headers.size()) {
				throw new IllegalStateException("Unexpected row on page " + name + ": " + cells);
			}
			if (!isBefore(cells.getFirst())) {
				rows.add(cells);
			}
		}
		return rows;
	}

	private static boolean isBefore(String date) {
		try {
			return GpwRawFiles.parseDate(date) < FROM;
		} catch (IllegalArgumentException e) {
			return false;
		}
	}
}
