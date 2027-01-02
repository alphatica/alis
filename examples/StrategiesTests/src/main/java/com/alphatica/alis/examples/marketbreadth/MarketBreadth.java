package com.alphatica.alis.examples.marketbreadth;

import com.alphatica.alis.data.gpw.load.GpwLoader;
import com.alphatica.alis.data.market.MarketData;
import com.alphatica.alis.data.time.Time;
import com.alphatica.alis.examples.minmax.MinMaxRatioStrategy;
import com.alphatica.alis.trading.account.Account;
import com.alphatica.alis.trading.account.actions.AccountActionException;
import com.alphatica.alis.trading.strategy.StrategyExecutor;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.ExecutionException;

public class MarketBreadth {
	private static final String WORK_DIR = System.getProperty("user.home") + File.separator + "Alphatica" + File.separator + "gpw";

	@SuppressWarnings("java:S106") // Suppress warning about 'System.out.println'
	public static void main(String[] args) throws IOException, ExecutionException, InterruptedException, AccountActionException {
		MarketData gpwData = GpwLoader.load(Path.of(WORK_DIR)).data();
		StrategyExecutor executor = new StrategyExecutor().withInitialCash(67772)
														  .withTimeRange(new Time(2007_07_09), new Time(2025_01_01))
														  .withCommissionRate(0);
		Account account = executor.execute(gpwData, new MinMaxRatioStrategy());
		System.out.println("Account: " + account.getNAV());
	}
}
