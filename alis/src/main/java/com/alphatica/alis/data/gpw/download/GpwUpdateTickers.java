package com.alphatica.alis.data.gpw.download;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

final class GpwUpdateTickers {

	private static final Logger LOG = LogManager.getLogger(GpwUpdateTickers.class);
	private static final String CARD_URL =
			"https://www.gpw.pl/ajaxindex.php?start=infoTab&format=html&action=GPWListaSp&gls_isin=%s&lang=PL";

	private final Path gpwDirectory;
	private final GpwRequester requester;
	private final GpwProgress progress;
	private final PrintStream out;

	GpwUpdateTickers(Path gpwDirectory, GpwRequester requester, GpwProgress progress, PrintStream out) {
		this.gpwDirectory = gpwDirectory;
		this.requester = requester;
		this.progress = progress;
		this.out = out;
	}

	void update(List<GpwXlsDay.Line> lastSession) throws IOException {
		Map<String, String> previousNames = lastNames(gpwDirectory.resolve("raw").resolve("stocks"));
		updateTickers(lastSession, previousNames);
	}

	private void updateTickers(List<GpwXlsDay.Line> lastSession, Map<String, String> previousNames) throws IOException {
		GpwTickerList list = GpwTickerList.load(gpwDirectory.resolve(GpwTickerList.FILE));
		List<GpwXlsDay.Line> asked = lastSession.stream()
				.filter(line -> !GpwInstrumentName.isSameName(line.name(), previousNames.get(line.cells().get(1)))
						|| list.ticker(line.cells().get(1)).isEmpty())
				.toList();
		long started = requester.now();
		for (int done = 0; done < asked.size(); done++) {
			GpwXlsDay.Line line = asked.get(done);
			String isin = line.cells().get(1);
			progress.report(GpwStage.TICKERS, done, asked.size(), done == 0 ? -1
					: Math.round((requester.now() - started) / (double) done * (asked.size() - done) / 1000.0));
			String reason = reason(isin, line.name(), previousNames);
			try {
				Optional<GpwCompanyCard> card = GpwCompanyCardParser.parse(requester.fragment(CARD_URL.formatted(isin)));
				if (card.isEmpty()) {
					out.printf("%s %s (%s): not listed%n", isin, line.name(), reason);
				} else {
					out.printf("%s %s (%s): %s %s%n", isin, line.name(), reason, card.get().ticker(),
							list.update(isin, card.get().ticker()));
				}
			} catch (GpwNotRespondingException e) {
				out.printf("%s %s (%s): failed, skipped (%s)%n", isin, line.name(), reason, e.getCause());
				LOG.warn("Company card {} {} ({}) failed, skipped", isin, line.name(), reason, e);
			}
		}
		progress.report(GpwStage.TICKERS, asked.size(), asked.size(), 0);
	}

	private static String reason(String isin, String name, Map<String, String> previousNames) {
		String previous = previousNames.get(isin);
		if (previous == null) {
			return "new ISIN";
		}
		return GpwInstrumentName.isSameName(name, previous) ? "no ticker" : "renamed from " + previous;
	}

	private static Map<String, String> lastNames(Path stocks) throws IOException {
		Map<String, GpwRawRow> last = new HashMap<>();
		if (Files.isDirectory(stocks)) {
			List<GpwRawProblem> problems = new ArrayList<>();
			try (Stream<Path> files = Files.list(stocks)) {
				for (Path file : files.filter(path -> path.toString().endsWith(GpwRawFiles.EXTENSION)).toList()) {
					for (GpwRawRow row : GpwRawFiles.read(file, problems)) {
						last.merge(row.isin(), row, (a, b) -> a.time() >= b.time() ? a : b);
					}
				}
			}
		}
		Map<String, String> names = HashMap.newHashMap(last.size());
		last.forEach((isin, row) -> names.put(isin, row.name()));
		return names;
	}
}
