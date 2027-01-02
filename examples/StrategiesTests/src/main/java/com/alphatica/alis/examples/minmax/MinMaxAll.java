package com.alphatica.alis.examples.minmax;

import com.alphatica.alis.data.gpw.load.GpwLoader;
import com.alphatica.alis.data.market.Market;
import com.alphatica.alis.data.market.MarketData;
import com.alphatica.alis.data.time.Time;
import com.alphatica.alis.trading.MarketScore;
import com.alphatica.alis.trading.account.Account;
import com.alphatica.alis.trading.account.actions.AccountActionException;
import com.alphatica.alis.trading.strategy.StrategyExecutor;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import java.util.concurrent.ExecutionException;

import static com.alphatica.alis.data.market.MarketFilters.STOCKS;

public class MinMaxAll {
	private static final String WORK_DIR = System.getProperty("user.home") + File.separator + "Alphatica" + File.separator + "gpw";

	public static void main(String[] args) throws IOException, ExecutionException, InterruptedException, AccountActionException {
		MarketData gpwData = GpwLoader.load(Path.of(WORK_DIR)).data();
		List<Market> markets = gpwData.listMarkets(STOCKS);
		for (int length = 120; length <= 250; length += 10) {
			checkLength(length, markets, gpwData);
		}
	}

	@SuppressWarnings("java:S106") // Suppress warning about 'System.out.println'
	private static void checkLength(int length, List<Market> markets, MarketData gpwData) throws AccountActionException {
		List<MarketScore> scores = new ArrayList<>();
		MinMaxStrategy minMaxStrategy = new MinMaxStrategy(length);
		for (Market market : markets) {
			MarketData marketData = gpwData.fromSingle(market);
			StrategyExecutor executor = new StrategyExecutor().withInitialCash(100_000).withTimeRange(new Time(2007_07_09), new Time(2025_01_01));
			Account account = executor.execute(marketData, minMaxStrategy);
			scores.add(new MarketScore(market.getName(), account.getNAV()));
		}
		OptionalDouble average = scores.stream().mapToDouble(MarketScore::value).average();
		if (average.isPresent()) {
			System.out.printf("Length: %d Average profit: %.0f%n", length, average.getAsDouble());
		}
	}
}
