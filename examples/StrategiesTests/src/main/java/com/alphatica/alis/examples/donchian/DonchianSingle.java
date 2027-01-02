package com.alphatica.alis.examples.donchian;

import com.alphatica.alis.data.gpw.load.GpwLoader;
import com.alphatica.alis.data.market.MarketData;
import com.alphatica.alis.data.time.Time;
import com.alphatica.alis.trading.account.Account;
import com.alphatica.alis.trading.account.actions.AccountActionException;
import com.alphatica.alis.trading.strategy.StrategyExecutor;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.ExecutionException;

public class DonchianSingle {

	private static final String WORK_DIR = System.getProperty("user.home") + File.separator + "Alphatica" + File.separator + "gpw";

	@SuppressWarnings("java:S106") // Suppress warning about 'System.out.println'
	public static void main(String[] args) throws IOException, ExecutionException, InterruptedException, AccountActionException {
		MarketData gpwData = GpwLoader.load(Path.of(WORK_DIR)).data();
		double initialCash = 65585.79;
		StrategyExecutor executor = new StrategyExecutor().withInitialCash(initialCash).withTimeRange(new Time(2018_01_23), new Time(2025_01_01));
		Account account = executor.execute(gpwData, new DonchianStrategy(47, 116, true, false));
		System.out.println(account.getStats());
		System.out.printf("%.0f%n", account.getNAV());
	}
}
