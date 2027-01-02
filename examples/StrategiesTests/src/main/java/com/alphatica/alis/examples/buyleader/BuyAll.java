package com.alphatica.alis.examples.buyleader;

import com.alphatica.alis.data.gpw.load.GpwLoader;
import com.alphatica.alis.data.layer.Layer;
import com.alphatica.alis.data.market.MarketData;
import com.alphatica.alis.data.time.Time;
import com.alphatica.alis.data.time.TimeMarketDataSet;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutionException;

import static com.alphatica.alis.data.time.TimeMarketDataFilters.STOCKS;

public class BuyAll {
	private static final String WORK_DIR = System.getProperty("user.home") + File.separator + "Alphatica" + File.separator + "gpw";

	@SuppressWarnings("java:S106") // Suppress warning about 'System.out.println'
	public static void main(String[] args) throws IOException, ExecutionException, InterruptedException {
		MarketData gpwData = GpwLoader.load(Path.of(WORK_DIR)).data();
		BuyLeaderPortfolio portfolio = simulate(gpwData);
		System.out.println("Spent: " + portfolio.spent());
		System.out.println("Total: " + portfolio.totalValue());
	}

	private static BuyLeaderPortfolio simulate(MarketData gpwData) {
		BuyLeaderPortfolio portfolio = new BuyLeaderPortfolio();
		List<Time> times = gpwData.getTimes().stream().filter(t -> t.isAfter(new Time(2016_01_01))).toList();
		for (Time time : times) {
			processSession(gpwData.snapshotAt(time), portfolio);
		}
		return portfolio;
	}

	private static void processSession(TimeMarketDataSet data, BuyLeaderPortfolio portfolio) {
		var markets = data.listUpToDateMarkets(STOCKS);
		if (markets.size() <= 100) {
			return;
		}
		double perStock = 100.0 / markets.size();
		for (var market : markets) {
			double price = market.getData(Layer.OPEN, 0);
			double newSize = perStock / price;
			if (Double.isFinite(newSize) && Double.isFinite(price)) {
				portfolio.buy(market.getMarketName(), perStock, price);
			}
		}
	}
}
