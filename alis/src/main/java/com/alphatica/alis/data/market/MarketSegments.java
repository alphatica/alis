package com.alphatica.alis.data.market;

import com.alphatica.alis.data.time.Time;
import com.alphatica.alis.data.time.TimeMarketData;
import com.alphatica.alis.data.time.TimeMarketDataSet;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

public final class MarketSegments {

	private MarketSegments() {
	}

	public static List<Market> sorted(Collection<Market> segments) {
		List<Market> sorted = new ArrayList<>(segments);
		sorted.sort(Comparator.comparing(MarketSegments::first));
		for (int i = 1; i < sorted.size(); i++) {
			Market previous = sorted.get(i - 1);
			Market next = sorted.get(i);
			if (!last(previous).isBefore(first(next))) {
				throw new IllegalArgumentException("Segments of " + next.getName() + " overlap: " + first(previous) + ".."
						+ last(previous) + " and " + first(next) + ".." + last(next));
			}
		}
		return List.copyOf(sorted);
	}

	public static int indexAt(List<Market> segments, Time time) {
		for (int i = segments.size() - 1; i >= 0; i--) {
			List<Time> times = segments.get(i).getTimes();
			if (!times.isEmpty() && !times.getFirst().isAfter(time)) {
				return i == segments.size() - 1 || !times.getLast().isBefore(time) ? i : -1;
			}
		}
		return -1;
	}

	public static Market at(List<Market> segments, Time time) {
		int index = indexAt(segments, time);
		return index < 0 ? null : segments.get(index);
	}

	public static Market quotedAt(List<Market> segments, Time time) {
		if (segments.size() == 1) {
			Market market = segments.getFirst();
			List<Time> times = market.getTimes();
			return times.isEmpty() || times.getFirst().isAfter(time) ? null : market;
		}
		return at(segments, time);
	}

	public static SnapshotCursor snapshotCursor(List<List<Market>> segments, Map<MarketName, Integer> positions) {
		MarketCursor[] cursors = segments.stream().map(MarketSegments::cursor).toArray(MarketCursor[]::new);
		return time -> {
			TimeMarketData[] data = new TimeMarketData[cursors.length];
			for (int i = 0; i < data.length; i++) {
				data[i] = cursors[i].atOrPrevious(time);
			}
			return new TimeMarketDataSet(positions, data, time);
		};
	}

	private static MarketCursor cursor(List<Market> segments) {
		if (segments.size() == 1) {
			return segments.getFirst().cursor();
		}
		MarketCursor[] cursors = segments.stream().map(Market::cursor).toArray(MarketCursor[]::new);
		return time -> {
			int index = indexAt(segments, time);
			return index < 0 ? null : cursors[index].atOrPrevious(time);
		};
	}

	private static Time first(Market market) {
		List<Time> times = market.getTimes();
		if (times.isEmpty()) {
			throw new IllegalArgumentException("Segment of " + market.getName() + " has no sessions");
		}
		return times.getFirst();
	}

	private static Time last(Market market) {
		return market.getTimes().getLast();
	}
}
