package com.alphatica.alis.data.gpw.load;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.alphatica.alis.data.StandardMarketData;
import com.alphatica.alis.data.gpw.load.GpwEvent.Kind;
import com.alphatica.alis.data.gpw.load.GpwEvent.Severity;
import com.alphatica.alis.data.layer.Layer;
import com.alphatica.alis.data.loader.DataProcessingException;
import com.alphatica.alis.data.loader.ohlcv.OHLCVData;
import com.alphatica.alis.data.market.Market;
import com.alphatica.alis.data.market.MarketName;
import com.alphatica.alis.data.market.MarketType;
import com.alphatica.alis.data.time.Time;
import com.alphatica.alis.tools.java.TaskExecutor;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutionException;

/**
 * Loads quotes downloaded from gpw.pl and written by {@code GpwDataBuilder} as
 * 'time,open,high,low,close,volume' files, named by exchange ticker.
 * <p>
 * The work directory is the one holding 'data', or that directory itself. Stocks are read from
 * data/stocks and indices from data/indices, so the market type comes from the directory. Closes
 * are already adjusted for splits, dividends and rights issues; PE, PB and MV stay unset, because
 * gpw.pl does not publish them in the quotation archive.
 */
public final class GpwLoader {

	private static final Logger LOG = LogManager.getLogger(GpwLoader.class);
	private static final String DATA_DIRECTORY = "data";
	private static final String STOCKS_DIRECTORY = "stocks";
	private static final String INDICES_DIRECTORY = "indices";
	private static final String QUOTES_SUFFIX = ".csv";
	private static final String INSTRUMENTS_FILE = "instruments.csv";
	private static final String INDICATORS_DIRECTORY = "indicators";

	private GpwLoader() {
	}

	public static GpwLoadResult load(Path directory) throws ExecutionException, InterruptedException, IOException {
		Path data = dataDirectory(directory);
		Path root = rootDirectory(directory);
		List<String> segmentProblems = new ArrayList<>();
		GpwSegments segments = GpwSegments.read(data.resolve(INSTRUMENTS_FILE), segmentProblems);
		StandardMarketData marketData = new StandardMarketData();
		addMarkets(marketData, data.resolve(STOCKS_DIRECTORY), MarketType.STOCK, segments);
		addMarkets(marketData, data.resolve(INDICES_DIRECTORY), MarketType.INDEX, segments);
		List<GpwEvent> problems = new ArrayList<>();
		segmentProblems.forEach(problem -> problems.add(new GpwEvent(Severity.ERROR, Kind.RAW_PROBLEM, "", null, null, problem,
				"Nothing to change: the next Update & Load with a new session rebuilds " + INSTRUMENTS_FILE + ".", false)));
		marketData.setDelistings(new GpwDelistingProblems(root.resolve(DelistingLoader.DELISTED_FILE), marketData, segments)
				.accepted(problems));
		problems.forEach(problem -> LOG.warn("Load problem in {}: {}", root, problem.description()));
		return new GpwLoadResult(marketData, problems);
	}

	static Path dataDirectory(Path directory) {
		Path normalized = directory.toAbsolutePath().normalize();
		return isData(normalized) ? normalized : normalized.resolve(DATA_DIRECTORY);
	}

	static Path rootDirectory(Path directory) {
		Path normalized = directory.toAbsolutePath().normalize();
		return isData(normalized) && normalized.getParent() != null ? normalized.getParent() : normalized;
	}

	private static boolean isData(Path normalized) {
		return normalized.getFileName() != null && DATA_DIRECTORY.equals(normalized.getFileName().toString());
	}

	private static void addMarkets(StandardMarketData marketData, Path directory, MarketType type, GpwSegments segments)
			throws ExecutionException, InterruptedException {
		File[] files = directory.toFile().listFiles((dir, name) -> name.endsWith(QUOTES_SUFFIX));
		if (files == null) {
			return;
		}
		TaskExecutor<List<Market>> executor = new TaskExecutor<>();
		for (File file : files) {
			executor.submit(() -> load(file, type, segments));
		}
		Map<MarketName, Market> single = new TreeMap<>();
		List<Market> split = new ArrayList<>();
		for (List<Market> markets : executor.getResults()) {
			if (markets.size() == 1) {
				single.put(markets.getFirst().getName(), markets.getFirst());
			} else {
				split.addAll(markets);
			}
		}
		marketData.addMarkets(single);
		marketData.addSegments(split);
	}

	private static List<Market> load(File file, MarketType type, GpwSegments segments) {
		OHLCVData quotes;
		try {
			quotes = OHLCVData.load(file, 0, 1, 2, 3, 4, 5, new Time(0));
			quotes.updateLayers(file.toPath().getParent().resolveSibling(INDICATORS_DIRECTORY).resolve(file.getName()).toFile(),
					Layer.MV, Layer.PE, Layer.PB);
		} catch (IOException e) {
			throw new DataProcessingException(e);
		}
		List<GpwSegments.Range> ranges = segments.of(type, quotes.getName());
		if (ranges.size() <= 1) {
			return List.of(quotes.toMarket(type));
		}
		return ranges.stream()
				.map(range -> quotes.toMarket(type, range.from(), range.to()))
				.filter(market -> !market.getTimes().isEmpty())
				.toList();
	}
}
