package com.alphatica.alis.studio.logic.trading.signals;

import com.alphatica.alis.data.StandardMarketData;
import com.alphatica.alis.data.loader.stooq.StooqMarket;
import com.alphatica.alis.data.market.MarketName;
import com.alphatica.alis.data.market.MarketType;
import com.alphatica.alis.data.time.Time;
import com.alphatica.alis.data.time.TimeMarketDataSet;
import com.alphatica.alis.trading.account.Account;
import com.alphatica.alis.trading.order.Order;
import com.alphatica.alis.trading.strategy.Strategy;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static com.alphatica.alis.trading.order.Direction.BUY;
import static com.alphatica.alis.trading.order.Direction.SELL;
import static com.alphatica.alis.trading.order.OrderSize.PERCENTAGE;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SignalsProviderTest {

	private static final MarketName ABC = new MarketName("abc");

	@Test
	void shouldAcceptImmutableEmptyOrderList() throws Exception {
		List<Object[]> rows = SignalsProvider.fromTime(strategy(data -> List.of()), marketData(), new Time(20240102));

		assertTrue(rows.isEmpty());
	}

	@Test
	void shouldListImmutableOrdersNewestSessionFirstHighestPriorityFirst() throws Exception {
		Strategy strategy = strategy(data -> List.of(new Order(ABC, SELL, PERCENTAGE, 5.0, 2.0), new Order(ABC, BUY, PERCENTAGE, 5.0, 1.0)));

		List<Object[]> rows = SignalsProvider.fromTime(strategy, marketData(), new Time(20240103));

		assertEquals(4, rows.size());
		assertArrayEquals(new Object[]{20240104, "abc", "Sell", 2.0}, new Object[]{rows.get(0)[0], rows.get(0)[1], rows.get(0)[2], rows.get(0)[3]});
		assertArrayEquals(new Object[]{20240104, "abc", "Buy", 1.0}, new Object[]{rows.get(1)[0], rows.get(1)[1], rows.get(1)[2], rows.get(1)[3]});
		assertEquals(20240103, rows.get(3)[0]);
	}

	private static Strategy strategy(Function<TimeMarketDataSet, List<Order>> orders) {
		return new Strategy() {
			@Override
			public List<Order> afterClose(TimeMarketDataSet data, Account account) {
				return orders.apply(data);
			}
		};
	}

	private static StandardMarketData marketData() {
		int[] sessions = {20240102, 20240103, 20240104};
		float[] newestFirst = {12f, 11f, 10f};
		float[][] columns = {newestFirst, newestFirst, newestFirst, newestFirst, newestFirst, newestFirst};
		StandardMarketData data = new StandardMarketData();
		data.addMarkets(Map.of(ABC, new StooqMarket(ABC, MarketType.STOCK, sessions, columns)));
		return data;
	}
}
