package com.alphatica.alis.data.gpw.build;

import com.alphatica.alis.data.gpw.download.GpwFullDownload;
import com.alphatica.alis.data.gpw.download.GpwInstrumentName;
import com.alphatica.alis.data.gpw.download.GpwNewConnectRaw;
import com.alphatica.alis.data.gpw.download.GpwRawProblem;
import com.alphatica.alis.data.gpw.download.GpwTickerList;
import com.alphatica.alis.data.gpw.load.GpwEvent;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

public final class GpwDataBuilder {

	public static final String DATA_DIRECTORY = "data";
	public static final String INSTRUMENTS_FILE = "instruments.csv";
	public static final String ADJUSTMENTS_FILE = "adjustments.csv";

	private static final String RAW_DIRECTORY = "raw";
	private static final String STOCKS = "stocks";
	private static final String INDICES = "indices";
	private static final String INDICATORS = "indicators";
	private static final String INDEX_SUFFIX = "_idx";

	private final GpwTickerList tickers;
	private final List<String> messages = new ArrayList<>();
	private final List<GpwEvent> problems = new ArrayList<>();
	private final Set<String> stockMarkets = new HashSet<>();
	private final GpwDataCatalog catalog = new GpwDataCatalog();

	private GpwDataBuilder(GpwTickerList tickers) {
		this.tickers = tickers;
	}

	public static void build(Path gpwDirectory, PrintStream out, LocalDate today) throws IOException {
		GpwDataBuilder builder = new GpwDataBuilder(GpwTickerList.load(gpwDirectory.resolve(GpwTickerList.FILE)));
		Path raw = gpwDirectory.resolve(RAW_DIRECTORY);
		Path temp = gpwDirectory.resolve(DATA_DIRECTORY + ".tmp");
		GpwFullDownload.deleteRecursively(temp);
		List<GpwRawProblem> problems = new ArrayList<>();
		List<String> rawMessages = new ArrayList<>();
		Path newConnect = raw.resolve(GpwNewConnectRaw.DIRECTORY);
		List<GpwIsinSeries> stocks = GpwIsinSeries.withNewConnect(GpwIsinSeries.read(raw.resolve(STOCKS), problems, rawMessages),
				newConnect, problems, rawMessages);
		List<GpwIsinSeries> indices = GpwIsinSeries.read(raw.resolve(INDICES), problems, rawMessages);
		builder.messages.addAll(rawMessages);
		out.printf("raw: %d stock ISINs (%d with NewConnect rows), %d index ISINs, %d problems%n", stocks.size(),
				stocks.stream().filter(series -> !series.newConnect().isEmpty()).count(), indices.size(), problems.size());
		GpwNewConnectEvents.missing(newConnect).ifPresent(builder.problems::add);
		problems.forEach(problem -> out.printf("  %s:%d %s: %s%n", problem.file(), problem.line(), problem.reason(), problem.text()));
		GpwFundamentals fundamentals = GpwFundamentals.read(raw, stocks, builder.messages);
		NavigableSet<Integer> sessions = GpwIsinSeries.sessions(stocks);
		builder.writeStocks(stocks, sessions, temp, new GpwStockSegments(builder.catalog, fundamentals, stocks, sessions), out);
		builder.writeIndices(indices, temp.resolve(INDICES), out);
		builder.catalog.writeInstruments(temp.resolve(INSTRUMENTS_FILE));
		Path data = gpwDirectory.resolve(DATA_DIRECTORY);
		Path oldAdjustments = gpwDirectory.resolve(ADJUSTMENTS_FILE);
		builder.catalog.writeAdjustments(temp.resolve(ADJUSTMENTS_FILE),
				Files.isRegularFile(data.resolve(ADJUSTMENTS_FILE)) ? data.resolve(ADJUSTMENTS_FILE) : oldAdjustments, today);
		List<String> removed = GpwDataSync.removed(temp, data);
		GpwDataSync.checkRemoved(temp, data, removed, out);
		GpwBuildEvents.write(temp, data, problems, rawMessages, builder.problems, stocks, sessions, removed, today);
		GpwDataSync.Result result = GpwDataSync.apply(temp, data, removed);
		Files.deleteIfExists(oldAdjustments);
		out.printf("Written %s: %d files changed, %d unchanged, %d removed%n", data, result.written(), result.unchanged(),
				result.removed());
		builder.messages.forEach(message -> out.println("  " + message));
	}

	private void writeStocks(List<GpwIsinSeries> series, NavigableSet<Integer> sessions, Path data, GpwStockSegments builder,
							 PrintStream out) throws IOException {
		List<GpwIsinSeries> traded = series.stream().filter(GpwIsinSeries::isTraded).toList();
		Map<String, List<List<GpwIsinSeries>>> markets = new TreeMap<>();
		List<GpwChains.Unjoined> unjoined = new ArrayList<>();
		for (List<GpwIsinSeries> chain : GpwChains.find(traded, sessions, messages, unjoined)) {
			markets.computeIfAbsent(stockName(chain.getLast()), ignored -> new ArrayList<>()).add(chain);
		}
		renameOverlapping(markets);
		problems.addAll(GpwChains.notJoined(markets, unjoined));
		GpwChains.removeOverlaps(markets, messages, problems);
		stockMarkets.addAll(markets.keySet());
		long[] written = builder.write(markets, data.resolve(STOCKS), data.resolve(INDICATORS));
		problems.addAll(catalog.pending());
		out.printf("stocks: %d ISINs, %d without a traded session, %d markets, %d rows, %d adjustments, %d indicator rows%n",
				series.size(), series.size() - traded.size(), markets.size(), written[0], catalog.adjustmentCount(), written[1]);
	}

	private void writeIndices(List<GpwIsinSeries> series, Path directory, PrintStream out) throws IOException {
		Map<String, List<List<GpwIsinSeries>>> markets = new TreeMap<>();
		for (GpwIsinSeries isin : series) {
			markets.computeIfAbsent(indexName(isin), ignored -> new ArrayList<>()).add(List.of(isin));
		}
		GpwChains.removeOverlaps(markets, messages, problems);
		long rows = GpwIndexMarkets.write(markets, new GpwCsvWriter(directory), catalog);
		out.printf("indices: %d ISINs, %d markets, %d rows%n", series.size(), markets.size(), rows);
	}

	private void renameOverlapping(Map<String, List<List<GpwIsinSeries>>> markets) {
		for (String name : List.copyOf(markets.keySet())) {
			List<List<GpwIsinSeries>> chains = markets.get(name);
			for (List<GpwIsinSeries> chain : List.copyOf(chains)) {
				Optional<String> previous = chain.getLast().previousName();
				Optional<List<GpwIsinSeries>> longer = chains.stream()
						.filter(other -> other != chain && overlap(chain, other) && other.getLast().last() > chain.getLast().last())
						.findFirst();
				if (longer.isPresent() && previous.isPresent() && marketTicker(chain.getLast().isin()).isEmpty()) {
					String newName = symbol(previous.get());
					chains.remove(chain);
					markets.computeIfAbsent(newName, ignored -> new ArrayList<>()).add(chain);
					String message = "Renamed " + GpwChains.isins(chain) + " from " + name + " to " + newName + ", overlaps "
							+ GpwChains.isins(longer.get());
					messages.add(message);
					problems.add(GpwChains.renamed(newName, chain, message, "Nothing to change in the data: quotes of " + GpwChains.isins(chain)
							+ " are in market " + newName + ", because " + name + " is " + GpwChains.isins(longer.get()) + "."));
				}
			}
		}
	}

	private String indexName(GpwIsinSeries isin) {
		String name = symbol(isin.lastName());
		if (!stockMarkets.contains(name)) {
			return name;
		}
		String newName = name + INDEX_SUFFIX;
		String message = "Renamed " + List.of(isin.isin()) + " from " + name + " to " + newName + ", same name as a stock";
		messages.add(message);
		problems.add(GpwChains.renamed(newName, List.of(isin), message, "Nothing to change: this index is in market " + newName
				+ ", because " + name + " is a stock."));
		return newName;
	}

	private static boolean overlap(List<GpwIsinSeries> a, List<GpwIsinSeries> b) {
		return a.getFirst().first() <= b.getLast().last() && b.getFirst().first() <= a.getLast().last();
	}

	private String stockName(GpwIsinSeries newest) {
		return marketTicker(newest.isin()).orElseGet(() -> symbol(newest.lastName()));
	}

	private Optional<String> marketTicker(String isin) {
		return tickers.ticker(isin).map(GpwSymbol::safe).filter(ticker -> !ticker.isEmpty());
	}

	private static String symbol(String encodedName) {
		return GpwSymbol.fileName(new GpwInstrumentName(encodedName));
	}
}
