package com.alphatica.alis.data.gpw.build;

import com.alphatica.alis.data.gpw.download.GpwRawRow;

import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class GpwMonthCloses {

	private final Map<YearMonth, Map<String, Double>> closes = new HashMap<>();
	private final Map<YearMonth, Map<String, String>> isinsByName = new HashMap<>();
	private final Map<YearMonth, Integer> lastSessions = new HashMap<>();

	GpwMonthCloses(List<GpwIsinSeries> stocks) {
		stocks.forEach(this::add);
	}

	private void add(GpwIsinSeries series) {
		int key = -1;
		YearMonth month = null;
		int last = 0;
		Map<String, Double> monthCloses = Map.of();
		Map<String, String> monthIsins = Map.of();
		for (GpwRawRow row : series.rows()) {
			if (row.time() / 100 != key) {
				if (month != null) {
					lastSessions.merge(month, last, Math::max);
				}
				key = row.time() / 100;
				month = month(row.time());
				monthCloses = closes.computeIfAbsent(month, ignored -> new HashMap<>());
				monthIsins = isinsByName.computeIfAbsent(month, ignored -> new HashMap<>());
			}
			monthCloses.put(row.isin(), row.close());
			monthIsins.put(row.name(), row.isin());
			last = row.time();
		}
		if (month != null) {
			lastSessions.merge(month, last, Math::max);
		}
	}

	static YearMonth month(int time) {
		return YearMonth.of(time / 10_000, time / 100 % 100);
	}

	Integer lastSession(YearMonth month) {
		return lastSessions.get(month);
	}

	Double close(YearMonth month, String isin) {
		return closes.getOrDefault(month, Map.of()).get(isin);
	}

	String isinOf(YearMonth month, String name) {
		return isinsByName.getOrDefault(month, Map.of()).get(name);
	}

	Set<String> isins(YearMonth month) {
		return closes.getOrDefault(month, Map.of()).keySet();
	}
}
