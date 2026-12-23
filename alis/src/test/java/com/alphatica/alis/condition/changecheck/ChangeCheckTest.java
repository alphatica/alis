package com.alphatica.alis.condition.changecheck;

import com.alphatica.alis.condition.Condition;
import com.alphatica.alis.data.StandardMarketData;
import com.alphatica.alis.data.layer.Layer;
import com.alphatica.alis.data.loader.stooq.StooqMarket;
import com.alphatica.alis.data.market.Delisting;
import com.alphatica.alis.data.market.MarketData;
import com.alphatica.alis.data.market.MarketName;
import com.alphatica.alis.data.market.MarketType;
import com.alphatica.alis.data.time.Time;
import com.alphatica.alis.tools.data.TestData;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.stream.IntStream;

import static com.alphatica.alis.tools.java.NumberTools.percentChange;

class ChangeCheckTest {

	@Test
	void shouldCheckChange() throws ExecutionException, InterruptedException {
		MarketData data = new TestData("test_market");
		Condition condition = (market, allData) -> market.getTime().equals(new Time(99)) || market.getTime().equals(new Time(100));
		ChangeCheck check = ChangeCheck.condition(Condition.all(condition)).windowLength(10);
		ChangeCheckResult results = ChangeCheckExecutor.execute(check, data);
		Assertions.assertTrue(results.average().isPresent());
		double firstChange = percentChange(100, 110);
		double secondChange = percentChange(101, 111);
		Assertions.assertEquals((firstChange + secondChange) / 2, results.average().get(), 0.001);
		results.removeOverlapping();
		Assertions.assertEquals(firstChange, results.average().get(), 0.001);
	}

	@Test
	void shouldEndWindowAtDelisting() throws ExecutionException, InterruptedException {
		MarketData data = new TestData("test_market").withDelistings(new Delisting(new MarketName("test_market"), new Time(105), 50.0));
		Condition condition = (market, allData) -> market.getTime().equals(new Time(99));
		ChangeCheck check = ChangeCheck.condition(Condition.all(condition)).windowLength(10).withHigherThanMoves(List.of(4.0, 8.0));

		ChangeCheckResult results = ChangeCheckExecutor.execute(check, data);

		SingleMatchResult result = results.results().get(new Time(99)).getFirst();
		Assertions.assertEquals(new Time(100), result.openTime());
		Assertions.assertEquals(new Time(105), result.closeTime());
		Assertions.assertEquals(50.0, result.closePrice());
		Assertions.assertEquals(-50.0, result.change(), 0.001);
		Assertions.assertTrue(result.higherThanLevelsReached().get(0).reached());
		Assertions.assertFalse(result.higherThanLevelsReached().get(1).reached());
	}

	@Test
	void shouldEndWindowAtDelistingOnStartSession() throws ExecutionException, InterruptedException {
		MarketData data = new TestData("test_market").withDelistings(new Delisting(new MarketName("test_market"), new Time(100), 0.0));
		Condition condition = (market, allData) -> market.getTime().equals(new Time(99));
		ChangeCheck check = ChangeCheck.condition(Condition.all(condition)).windowLength(10);

		ChangeCheckResult results = ChangeCheckExecutor.execute(check, data);

		SingleMatchResult result = results.results().get(new Time(99)).getFirst();
		Assertions.assertEquals(new Time(100), result.closeTime());
		Assertions.assertEquals(-100.0, result.change(), 0.001);
	}

	@Test
	void shouldMeasureEachSegmentSeparately() throws ExecutionException, InterruptedException {
		MarketName seg = new MarketName("seg");
		StandardMarketData data = new StandardMarketData();
		data.addMarkets(Map.of(new MarketName("filler"), flat("filler", 1, 80, 1)));
		data.addSegments(List.of(flat("seg", 1, 20, 100), flat("seg", 31, 80, 200)));
		Condition condition = (market, allData) -> market.getMarketName().equals(seg)
				&& (market.getTime().equals(new Time(12)) || market.getTime().equals(new Time(40)));
		ChangeCheck check = ChangeCheck.condition(Condition.all(condition)).windowLength(20);

		ChangeCheckResult results = ChangeCheckExecutor.execute(check, data);

		Assertions.assertEquals(List.of(new Time(40)), List.copyOf(results.results().keySet()));
		SingleMatchResult result = results.results().get(new Time(40)).getFirst();
		Assertions.assertEquals(0.0, result.change(), 0.001);
		Assertions.assertEquals(200.0, result.closePrice(), 0.001);
	}

	private static StooqMarket flat(String name, int from, int to, float price) {
		int[] times = IntStream.rangeClosed(from, to).toArray();
		float[][] columns = new float[Layer.values().length][times.length];
		for (float[] column : columns) {
			Arrays.fill(column, price);
		}
		return new StooqMarket(new MarketName(name), MarketType.STOCK, times, columns);
	}
}
