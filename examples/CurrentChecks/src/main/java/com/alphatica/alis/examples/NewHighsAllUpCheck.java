package com.alphatica.alis.examples;

import com.alphatica.alis.data.FloatArraySlice;
import com.alphatica.alis.data.loader.stooq.StooqLoader;
import com.alphatica.alis.data.market.Market;
import com.alphatica.alis.data.market.MarketData;
import com.alphatica.alis.data.market.MarketName;
import com.alphatica.alis.data.time.Time;
import com.alphatica.alis.data.time.TimeMarketData;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutionException;

import static com.alphatica.alis.data.layer.Layer.CLOSE;
import static com.alphatica.alis.data.layer.Layer.HIGH;
import static com.alphatica.alis.data.market.MarketFilters.STOCKS;

public class NewHighsAllUpCheck {
	private static final String WORK_DIR = System.getProperty("user.home") + File.separator + "Alphatica" + File.separator + "stooq_gpw";
	private static final int HIGH_LOOKBACK = 260;
	private static final int MIN_NEW_HIGHS = 10;
	private static final int[] HORIZONS = {260};
	private static final int SKIP_SESSIONS = 260;
	private static final Time START = new Time(2010_01_01);

	public static void main(String[] args) throws IOException, ExecutionException, InterruptedException {
		StooqLoader.unzipNewPL(WORK_DIR, "Downloads");
		MarketData stooqData = StooqLoader.loadPL(WORK_DIR);
		check(stooqData);
	}

	@SuppressWarnings("java:S106") // Suppress warning about 'System.out.println'
	private static void check(MarketData stooqData) {
		Market wig = stooqData.getMarket(new MarketName("wig"));
		List<Time> wigTimes = wig.getTimes();
		List<Market> stocks = stooqData.listMarkets(STOCKS);
		Stats[] signalStats = new Stats[HORIZONS.length];
		Stats[] secondaryStats = new Stats[HORIZONS.length];
		Stats[] allStats = new Stats[HORIZONS.length];
		for (int h = 0; h < HORIZONS.length; h++) {
			signalStats[h] = new Stats();
			secondaryStats[h] = new Stats();
			allStats[h] = new Stats();
		}
		int nextAllowed = 0;
		for (int i = firstIndexAtOrAfter(wigTimes, START); i < wigTimes.size(); i++) {
			Time time = wigTimes.get(i);
			int newHighs = countNewHighsIfAllUp(stocks, time);
			boolean rawSignal = newHighs >= MIN_NEW_HIGHS;
			boolean signal = rawSignal && i >= nextAllowed;
			Stats[] dayStats = null;
			if (signal) {
				nextAllowed = i + SKIP_SESSIONS;
				dayStats = signalStats;
			} else if (rawSignal) {
				dayStats = secondaryStats;
			}
			String changes = record(wig, wigTimes, i, allStats, dayStats);
			if (signal) {
				System.out.println(time + " new highs: " + newHighs + changes);
			}
		}
		System.out.println();
		for (int h = 0; h < HORIZONS.length; h++) {
			System.out.printf("%d sessions: signals %s | secondary %s | all days %s%n", HORIZONS[h], signalStats[h], secondaryStats[h], allStats[h]);
		}
	}

	private static String record(Market wig, List<Time> wigTimes, int index, Stats[] allStats, Stats[] dayStats) {
		StringBuilder changes = new StringBuilder();
		for (int h = 0; h < HORIZONS.length; h++) {
			double change = futureChange(wig, wigTimes, index, HORIZONS[h]);
			allStats[h].add(change);
			if (dayStats != null) {
				dayStats[h].add(change);
				changes.append(formatChange(HORIZONS[h], change));
			}
		}
		return changes.toString();
	}

	private static double futureChange(Market wig, List<Time> wigTimes, int index, int horizon) {
		int future = index + horizon;
		if (future >= wigTimes.size()) {
			return Double.NaN;
		}
		double now = wig.getAt(wigTimes.get(index)).getData(CLOSE, 0);
		return (wig.getAt(wigTimes.get(future)).getData(CLOSE, 0) / now - 1) * 100;
	}

	private static String formatChange(int horizon, double change) {
		if (Double.isNaN(change)) {
			return "";
		}
		return String.format(" %d: %.1f%%", horizon, change);
	}

	private static int firstIndexAtOrAfter(List<Time> times, Time start) {
		int i = 0;
		while (i < times.size() && times.get(i).isBefore(start)) {
			i++;
		}
		return i;
	}

	private static int countNewHighsIfAllUp(List<Market> stocks, Time time) {
		int newHighs = 0;
		for (Market stock : stocks) {
			TimeMarketData data = stock.getAt(time);
			if (data != null && isNewHigh(data)) {
				if (data.getData(CLOSE, 0) <= data.getData(CLOSE, 1)) {
					return -1;
				}
				newHighs++;
			}
		}
		return newHighs;
	}

	private static boolean isNewHigh(TimeMarketData data) {
		FloatArraySlice high = data.getLayer(HIGH);
		if (high.size() <= HIGH_LOOKBACK || data.getLayer(CLOSE).size() < 2) {
			return false;
		}
		float today = high.get(0);
		for (int i = 1; i < HIGH_LOOKBACK; i++) {
			if (high.get(i) >= today) {
				return false;
			}
		}
		return true;
	}

	private static final class Stats {
		private double sum;
		private int up;
		private int count;

		void add(double change) {
			if (Double.isNaN(change)) {
				return;
			}
			sum += change;
			count++;
			if (change > 0) {
				up++;
			}
		}

		@Override
		public String toString() {
			return String.format("%d avg %.2f%% up %.0f%%", count, sum / count, 100.0 * up / count);
		}
	}
}
