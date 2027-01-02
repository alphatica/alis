package com.alphatica.alis.examples.ath;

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

public class AthPlusTime {

	private static final String WORK_DIR = System.getProperty("user.home") + File.separator + "Alphatica" + File.separator + "gpw";

	@SuppressWarnings("java:S106") // Suppress warning about 'System.out.println'
	public static void main(String[] args) throws IOException, ExecutionException, InterruptedException, AccountActionException {
		MarketData gpwData = GpwLoader.load(Path.of(WORK_DIR)).data();
		StrategyExecutor executor = new StrategyExecutor().withInitialCash(100_000).withTimeRange(new Time(2004_01_01), new Time(2025_01_01)).withVerbose(true);
		Account account = executor.execute(gpwData, new AthPlusTimeStrategy());
		System.out.printf("Account value: %.0f%n", account.getNAV());
		System.out.println(account.getStats());
		System.out.println(account.getMaxDD());
	}
}
