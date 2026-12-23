package com.alphatica.alis.data.gpw.download;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.alphatica.alis.data.loader.DataProcessingException;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Stream;

final class GpwTickerListBuilder {

	private static final Logger LOG = LogManager.getLogger(GpwTickerListBuilder.class);
	private static final String CARD_URL =
			"https://www.gpw.pl/ajaxindex.php?start=infoTab&format=html&action=GPWListaSp&gls_isin=%s&lang=PL";
	private static final long DELAY_MILLIS = 3000;
	private static final long JITTER_MILLIS = 1000;

	private GpwTickerListBuilder() {
	}

	public static void main(String[] args) throws IOException {
		Path gpwDirectory = args.length > 0 ? Path.of(args[0]) : GpwFullDownload.DEFAULT_DIRECTORY;
		try (GpwHttpTransport http = new GpwHttpTransport()) {
			GpwRequester requester = new GpwRequester(http, DELAY_MILLIS, () -> ThreadLocalRandom.current().nextLong(JITTER_MILLIS + 1),
					System::currentTimeMillis, Thread::sleep, () -> false, System.out, url -> {
					});
			build(gpwDirectory, isin -> card(requester, isin), System.out);
		}
	}

	static byte[] card(GpwRequester requester, String isin) {
		try {
			return requester.fragment(CARD_URL.formatted(isin));
		} catch (GpwNotRespondingException e) {
			throw new DataProcessingException(DataProcessingException.Reason.LOAD_FAILED, e);
		}
	}

	public static void build(Path gpwDirectory, Function<String, byte[]> cards, PrintStream out) throws IOException {
		build(gpwDirectory, cards, out, false, (done, total) -> {
		});
	}

	static void build(Path gpwDirectory, Function<String, byte[]> cards, PrintStream out, boolean skipKnown,
					  BiConsumer<Integer, Integer> onCard) throws IOException {
		Map<String, String> names = lastSessionNames(gpwDirectory.resolve("raw").resolve("stocks"), out);
		GpwTickerList list = GpwTickerList.load(gpwDirectory.resolve(GpwTickerList.FILE));
		if (skipKnown) {
			names.keySet().removeIf(isin -> list.ticker(isin).isPresent());
			out.printf("%d ISINs without a ticker in %s%n", names.size(), GpwTickerList.FILE);
		}
		Map<GpwTickerList.Change, Integer> changes = new TreeMap<>();
		int notListed = 0;
		int failed = 0;
		int done = 0;
		for (Map.Entry<String, String> entry : names.entrySet()) {
			done++;
			onCard.accept(done - 1, names.size());
			String isin = entry.getKey();
			Optional<GpwCompanyCard> card;
			try {
				card = GpwCompanyCardParser.parse(cards.apply(isin));
			} catch (DataProcessingException e) {
				failed++;
				out.printf("%d/%d %s %s: failed, skipped (%s)%n", done, names.size(), isin, entry.getValue(), e.getException());
				LOG.warn("Company card {} {} failed, skipped", isin, entry.getValue(), e);
				continue;
			}
			if (card.isEmpty()) {
				notListed++;
				out.printf("%d/%d %s %s: not listed%n", done, names.size(), isin, entry.getValue());
				continue;
			}
			String previous = list.ticker(isin).orElse("");
			GpwTickerList.Change change = list.update(isin, card.get().ticker());
			changes.merge(change, 1, Integer::sum);
			out.printf("%d/%d %s %s: %s %s%s%n", done, names.size(), isin, entry.getValue(), card.get().ticker(), change,
					change == GpwTickerList.Change.CHANGED ? " (was " + previous + ")" : "");
		}
		out.printf("Added %d, changed %d, unchanged %d, not listed %d, failed %d; %s has %d entries%n",
				changes.getOrDefault(GpwTickerList.Change.ADDED, 0), changes.getOrDefault(GpwTickerList.Change.CHANGED, 0),
				changes.getOrDefault(GpwTickerList.Change.UNCHANGED, 0), notListed, failed, GpwTickerList.FILE,
				list.entries().size());
	}

	private static Map<String, String> lastSessionNames(Path stocks, PrintStream out) throws IOException {
		List<GpwRawProblem> problems = new ArrayList<>();
		Map<String, String> names = new TreeMap<>();
		int lastSession = Integer.MIN_VALUE;
		long rowCount = 0;
		try (Stream<Path> files = Files.list(stocks)) {
			for (Path file : files.filter(path -> path.toString().endsWith(GpwRawFiles.EXTENSION)).sorted().toList()) {
				for (GpwRawRow row : GpwRawFiles.read(file, problems)) {
					rowCount++;
					if (row.time() > lastSession) {
						lastSession = row.time();
						names.clear();
					}
					if (row.time() == lastSession) {
						names.put(row.isin(), row.name());
					}
				}
			}
		}
		if (rowCount == 0) {
			throw new IOException("No rows in " + stocks);
		}
		out.printf("raw/stocks: %d rows, %d problems; last session %d: %d ISINs%n", rowCount, problems.size(), lastSession,
				names.size());
		return names;
	}
}
