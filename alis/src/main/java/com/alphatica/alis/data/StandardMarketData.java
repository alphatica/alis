package com.alphatica.alis.data;

import com.alphatica.alis.data.market.Delisting;
import com.alphatica.alis.data.market.Delistings;
import com.alphatica.alis.data.market.Market;
import com.alphatica.alis.data.market.MarketData;
import com.alphatica.alis.data.market.MarketName;
import com.alphatica.alis.data.market.MarketSegments;
import com.alphatica.alis.data.market.SnapshotCursor;
import com.alphatica.alis.data.time.Time;
import com.alphatica.alis.data.time.TimeMarketData;
import com.alphatica.alis.data.time.TimeMarketDataSet;
import com.alphatica.alis.data.time.TimeMarketDataSetCache;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.function.Predicate;

public class StandardMarketData implements MarketData {
	private final Map<MarketName, List<Market>> markets;
	private final TimeMarketDataSetCache snapshotCache;
	private List<Time> times;
	private Delistings delistings;
	private Ordering ordering;

	public StandardMarketData() {
		markets = new HashMap<>();
		snapshotCache = new TimeMarketDataSetCache(this);
		times = new ArrayList<>();
		delistings = Delistings.empty();
		ordering = new Ordering(List.of(), Map.of());
	}

	public void addMarkets(Map<MarketName, Market> newMarkets) {
		newMarkets.forEach((name, market) -> markets.put(name, List.of(market)));
		refresh();
	}

	public void addSegments(List<Market> segments) {
		Map<MarketName, List<Market>> grouped = new HashMap<>();
		for (Market segment : segments) {
			grouped.computeIfAbsent(segment.getName(), name -> new ArrayList<>(markets.getOrDefault(name, List.of())))
					.add(segment);
		}
		Map<MarketName, List<Market>> sorted = HashMap.newHashMap(grouped.size());
		grouped.forEach((name, all) -> sorted.put(name, MarketSegments.sorted(all)));
		markets.putAll(sorted);
		refresh();
	}

	public int removeMarkets(Set<MarketName> marketsToRemove) {
		int countRemoved = 0;
		for (MarketName marketName : marketsToRemove) {
			var removed = markets.remove(marketName);
			if (removed != null) {
				countRemoved++;
			}
		}
		refresh();
		return countRemoved;
	}

	public void setDelistings(List<Delisting> newDelistings) {
		this.delistings = new Delistings(newDelistings, times);
	}

	@Override
	public List<Time> getTimes() {
		return times;
	}

	@Override
	public Market getMarket(MarketName marketName) {
		List<Market> segments = markets.get(marketName);
		return segments == null ? null : segments.getLast();
	}

	@Override
	public Market getMarket(MarketName marketName, Time time) {
		List<Market> segments = markets.get(marketName);
		return segments == null ? null : MarketSegments.quotedAt(segments, time);
	}

	@Override
	public List<Market> listMarkets(Predicate<Market> filter) {
		return markets.values().stream().flatMap(List::stream).filter(filter).toList();
	}

	@Override
	public List<Delisting> getDelistings() {
		return delistings.all();
	}

	@Override
	public List<Delisting> getDelistingsAt(Time session) {
		return delistings.at(session);
	}

	@Override
	public NavigableMap<Time, List<Delisting>> getDelistingsBySession() {
		return delistings.bySession();
	}

	@Override
	public TimeMarketDataSet snapshotAt(Time time) {
		Ordering current = ordering;
		TimeMarketData[] data = new TimeMarketData[current.segments().size()];
		for (int i = 0; i < data.length; i++) {
			Market market = MarketSegments.quotedAt(current.segments().get(i), time);
			data[i] = market == null ? null : market.getAtOrPrevious(time);
		}
		return new TimeMarketDataSet(current.positions(), data, time);
	}

	@Override
	public TimeMarketDataSet cachedSnapshotAt(Time time) {
		return snapshotCache.get(time);
	}

	@Override
	public SnapshotCursor snapshotCursor() {
		Ordering current = ordering;
		return MarketSegments.snapshotCursor(current.segments(), current.positions());
	}

	private void refresh() {
		this.times = markets.values().stream().flatMap(List::stream).flatMap(segment -> segment.getTimes().stream())
				.distinct().sorted().toList();
		this.ordering = buildOrdering();
		this.delistings = new Delistings(delistings.all(), times);
		snapshotCache.clear();
	}

	private Ordering buildOrdering() {
		List<MarketName> names = markets.keySet().stream().sorted().toList();
		List<List<Market>> segments = new ArrayList<>(names.size());
		Map<MarketName, Integer> namePositions = HashMap.newHashMap(names.size());
		for (int i = 0; i < names.size(); i++) {
			segments.add(markets.get(names.get(i)));
			namePositions.put(names.get(i), i);
		}
		return new Ordering(segments, namePositions);
	}

	private record Ordering(List<List<Market>> segments, Map<MarketName, Integer> positions) {
	}
}
