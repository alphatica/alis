package com.alphatica.alis.data.gpw.download;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

public record GpwStatus(State state, Integer lastSession, int missingDays, Integer pagesLeft, Integer instruments,
						long estimatedSeconds, boolean newConnectMissing) {

	public enum State {
		NONE, INTERRUPTED, READY
	}

	private static final double STOCK_PAGE_SECONDS = 31.5;
	private static final double INDEX_PAGE_SECONDS = 10;
	private static final double CARD_SECONDS = 3.7;
	private static final double DAY_SECONDS = 9;
	private static final double MONTH_SECONDS = 3.5;
	private static final double NEWCONNECT_DAY_SECONDS = 3.8;
	private static final LocalDate NEWCONNECT_START = LocalDate.of(2007, 8, 30);
	private static final int CARDS = 400;
	private static final int STOCKS = 955;
	private static final int INDICES = 85;

	public static GpwStatus read(Path gpwDirectory, LocalDate today) throws IOException {
		Path state = gpwDirectory.resolve(GpwFullDownload.STATE_FILE);
		double months = GpwStatistics.missingMonths(gpwDirectory, today).size() * MONTH_SECONDS;
		boolean newConnectMissing = !GpwNewConnectRaw.exists(gpwDirectory);
		if (Files.exists(state)) {
			int lastSession = GpwFullDownload.readState(state);
			LocalDate last = LocalDate.parse(Integer.toString(lastSession), DateTimeFormatter.BASIC_ISO_DATE);
			int missing = GpwUpdater.weekdays(last.plusDays(1), today).size();
			double newConnect = missing * NEWCONNECT_DAY_SECONDS + (newConnectMissing ? newConnectSeconds(last, 0) : 0);
			return new GpwStatus(State.READY, lastSession, missing, null, null, Math.round(missing * DAY_SECONDS + months + newConnect),
					newConnectMissing);
		}
		Path cache = newestCache(gpwDirectory);
		if (cache == null) {
			return new GpwStatus(State.NONE, null, 0, null, STOCKS + INDICES, fullDownloadSeconds(STOCKS, INDICES, months
					+ newConnectSeconds(today, 0)), newConnectMissing);
		}
		double newConnect = newConnectSeconds(today, cachedNewConnectDays(cache));
		GpwPageCache pages = new GpwPageCache(cache);
		Pages stocks = pages(pages, GpwInstrumentType.STOCK);
		Pages indices = pages(pages, GpwInstrumentType.INDEX);
		if (stocks == null || indices == null) {
			return new GpwStatus(State.INTERRUPTED, null, 0, null, STOCKS + INDICES, fullDownloadSeconds(STOCKS, INDICES,
					months + newConnect), newConnectMissing);
		}
		return new GpwStatus(State.INTERRUPTED, null, 0, stocks.left() + indices.left(), stocks.all() + indices.all(),
				fullDownloadSeconds(stocks.left(), indices.left(), months + newConnect), newConnectMissing);
	}

	private static long fullDownloadSeconds(int stocks, int indices, double other) {
		return Math.round(stocks * STOCK_PAGE_SECONDS + indices * INDEX_PAGE_SECONDS + CARDS * CARD_SECONDS + other);
	}

	private static double newConnectSeconds(LocalDate until, int cached) {
		return Math.max(0, GpwUpdater.weekdays(NEWCONNECT_START, until).size() - cached) * NEWCONNECT_DAY_SECONDS;
	}

	private static int cachedNewConnectDays(Path cache) throws IOException {
		Path days = cache.resolve(GpwNewConnectDownload.key(NEWCONNECT_START)).getParent();
		if (!Files.isDirectory(days)) {
			return 0;
		}
		try (Stream<Path> files = Files.list(days)) {
			return (int) files.count();
		}
	}

	private record Pages(int left, int all) {
	}

	private static Pages pages(GpwPageCache cache, GpwInstrumentType type) throws IOException {
		String key = GpwPageCache.instrumentListKey(type);
		if (!cache.contains(key)) {
			return null;
		}
		List<GpwInstrumentName> names = GpwInstrumentListLoader.split(cache.read(key));
		int left = 0;
		for (GpwInstrumentName name : names) {
			if (!cache.contains(GpwPageCache.instrumentKey(type, name))) {
				left++;
			}
		}
		return new Pages(left, names.size());
	}

	private static Path newestCache(Path gpwDirectory) throws IOException {
		if (!Files.isDirectory(gpwDirectory)) {
			return null;
		}
		try (Stream<Path> directories = Files.list(gpwDirectory)) {
			return directories.filter(Files::isDirectory)
					.filter(path -> path.getFileName().toString().startsWith(GpwFullDownload.CACHE_PREFIX))
					.max(Comparator.comparing(path -> path.getFileName().toString()))
					.orElse(null);
		}
	}
}
