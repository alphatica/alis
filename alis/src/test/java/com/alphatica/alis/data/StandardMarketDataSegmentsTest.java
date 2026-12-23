package com.alphatica.alis.data;

import com.alphatica.alis.data.layer.Layer;
import com.alphatica.alis.data.loader.stooq.StooqMarket;
import com.alphatica.alis.data.market.Market;
import com.alphatica.alis.data.market.MarketData;
import com.alphatica.alis.data.market.MarketName;
import com.alphatica.alis.data.market.MarketType;
import com.alphatica.alis.data.market.SnapshotCursor;
import com.alphatica.alis.data.time.Time;
import com.alphatica.alis.data.time.TimeMarketData;
import com.alphatica.alis.data.time.TimeMarketDataSet;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import static com.alphatica.alis.data.layer.Layer.CLOSE;
import static com.alphatica.alis.data.market.MarketFilters.ALL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StandardMarketDataSegmentsTest {

	private static final MarketName ROB = new MarketName("rob");
	private static final MarketName ABC = new MarketName("abc");

	private final Market old = market(ROB, new int[]{3, 4, 5}, new float[]{30, 40, 50});
	private final Market fresh = market(ROB, new int[]{8, 9}, new float[]{8, 9});
	private final Market other = market(ABC, new int[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10}, new float[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10});
	private final StandardMarketData data = data();

	@Test
	void shouldListEverySegment() {
		assertEquals(3, data.listMarkets(ALL).size());
		assertTrue(data.listMarkets(ALL).contains(old));
		assertTrue(data.listMarkets(ALL).contains(fresh));
		assertEquals(10, data.getTimes().size());
	}

	@Test
	void shouldReturnNewestSegmentWithoutTime() {
		assertSame(fresh, data.getMarket(ROB));
	}

	@Test
	void shouldReturnSegmentQuotedAtTime() {
		assertNull(data.getMarket(ROB, new Time(2)));
		assertSame(old, data.getMarket(ROB, new Time(3)));
		assertSame(old, data.getMarket(ROB, new Time(5)));
		assertNull(data.getMarket(ROB, new Time(6)));
		assertNull(data.getMarket(ROB, new Time(7)));
		assertSame(fresh, data.getMarket(ROB, new Time(8)));
		assertSame(fresh, data.getMarket(ROB, new Time(10)));
		assertNull(data.getMarket(new MarketName("none"), new Time(8)));
	}

	@Test
	void shouldKeepEachSegmentWithinItsOwnSessions() {
		assertNull(old.getAtOrNext(new Time(6)));
		assertNull(fresh.getAtOrPrevious(new Time(7)));
		assertNull(old.getAt(new Time(8)));
		TimeMarketData firstOfNew = fresh.getAt(new Time(8));
		assertEquals(1, firstOfNew.getLayer(CLOSE).size());
		assertEquals(5, old.getAtOrPrevious(new Time(7)).getData(CLOSE, 0) / 10, 0.0);
	}

	@Test
	void shouldTakeSnapshotFromSegmentQuotedAtTime() {
		assertEquals(Map.of(), roles(data.snapshotAt(new Time(2))));
		assertEquals(Map.of(ROB, 40f), roles(data.snapshotAt(new Time(4))));
		assertEquals(Map.of(), roles(data.snapshotAt(new Time(6))));
		assertEquals(Map.of(ROB, 9f), roles(data.snapshotAt(new Time(9))));
		assertEquals(Map.of(ROB, 9f), roles(data.snapshotAt(new Time(10))));
		assertEquals(roles(data.snapshotAt(new Time(4))), roles(data.cachedSnapshotAt(new Time(4))));
	}

	@Test
	void shouldMoveCursorAcrossSegmentsLikeSnapshots() {
		SnapshotCursor cursor = data.snapshotCursor();
		for (int time = 1; time <= 10; time++) {
			assertEquals(roles(data.snapshotAt(new Time(time))), roles(cursor.at(new Time(time))), "time " + time);
		}
	}

	@Test
	void shouldRejectOverlappingSegments() {
		Market overlapping = market(ROB, new int[]{5, 6}, new float[]{1, 2});

		assertThrows(IllegalArgumentException.class, () -> data.addSegments(List.of(overlapping)));
		assertEquals(3, data.listMarkets(ALL).size());
	}

	@Test
	void shouldReplaceAllSegmentsWithAddMarkets() {
		Market single = market(ROB, new int[]{1, 2}, new float[]{1, 2});

		data.addMarkets(Map.of(ROB, single));

		assertEquals(List.of(single), data.listMarkets(market -> market.getName().equals(ROB)));
	}

	@Test
	void shouldApplySameRuleInDefaultMethods() {
		MarketData simple = new MarketData() {
			@Override
			public List<Time> getTimes() {
				return data.getTimes();
			}

			@Override
			public Market getMarket(MarketName marketName) {
				return data.getMarket(marketName);
			}

			@Override
			public List<Market> listMarkets(Predicate<Market> filter) {
				return data.listMarkets(filter);
			}
		};

		for (int time = 1; time <= 10; time++) {
			assertSame(data.getMarket(ROB, new Time(time)), simple.getMarket(ROB, new Time(time)), "time " + time);
			assertEquals(roles(data.snapshotAt(new Time(time))), roles(simple.snapshotAt(new Time(time))), "time " + time);
		}
	}

	private StandardMarketData data() {
		StandardMarketData result = new StandardMarketData();
		result.addMarkets(Map.of(ABC, other));
		result.addSegments(List.of(fresh, old));
		return result;
	}

	private static Map<MarketName, Float> roles(TimeMarketDataSet set) {
		TimeMarketData rob = set.get(ROB);
		return rob == null ? Map.of() : Map.of(ROB, rob.getData(CLOSE, 0));
	}

	private static StooqMarket market(MarketName name, int[] times, float[] closes) {
		float[][] columns = new float[Layer.values().length][times.length];
		for (float[] column : columns) {
			for (int i = 0; i < closes.length; i++) {
				column[closes.length - 1 - i] = closes[i];
			}
		}
		return new StooqMarket(name, MarketType.STOCK, times, columns);
	}
}
