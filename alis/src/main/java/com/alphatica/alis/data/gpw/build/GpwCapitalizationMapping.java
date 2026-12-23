package com.alphatica.alis.data.gpw.build;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class GpwCapitalizationMapping {

	private static final Logger LOG = LogManager.getLogger(GpwCapitalizationMapping.class);

	private final GpwMonthCloses closes;
	private final Map<YearMonth, Map<String, String>> found = new HashMap<>();
	private final Map<GpwCapitalizationLine, List<String>> pending = new LinkedHashMap<>();
	private final Set<GpwCapitalizationLine> byName = new HashSet<>();

	GpwCapitalizationMapping(GpwMonthCloses closes) {
		this.closes = closes;
	}

	Map<GpwCapitalizationLine, String> map(List<GpwCapitalizationLine> lines, List<String> messages) {
		Map<GpwCapitalizationLine, String> isins = new LinkedHashMap<>();
		for (GpwCapitalizationLine line : lines) {
			String isin = direct(line);
			if (isin == null) {
				List<String> candidates = candidates(line);
				if (candidates.size() == 1) {
					accept(isins, line, candidates.getFirst());
				} else {
					pending.put(line, candidates);
				}
			} else {
				byName.add(line);
				accept(isins, line, isin);
			}
		}
		propagate(isins);
		pending.forEach((line, candidates) -> LOG.warn("kap {} {}: no ISIN found, {} candidates, skipped", line.month(), line.name(),
				candidates.size()));
		if (!pending.isEmpty()) {
			messages.add("kap: " + pending.size() + " rows without ISIN skipped");
		}
		int dropped = dropRowsTakenByName(isins);
		if (dropped > 0) {
			messages.add("kap: " + dropped + " rows matched by price skipped, their ISIN has a row matched by name or ISIN in the same month");
		}
		return isins;
	}

	private int dropRowsTakenByName(Map<GpwCapitalizationLine, String> isins) {
		Set<String> taken = new HashSet<>();
		isins.forEach((line, isin) -> {
			if (byName.contains(line)) {
				taken.add(line.month() + " " + isin);
			}
		});
		List<GpwCapitalizationLine> dropped = isins.entrySet().stream()
				.filter(entry -> !byName.contains(entry.getKey()) && taken.contains(entry.getKey().month() + " " + entry.getValue()))
				.map(Map.Entry::getKey).toList();
		for (GpwCapitalizationLine line : dropped) {
			LOG.warn("kap {} {}: matched by price to {}, which has a row matched by name or ISIN, skipped", line.month(), line.name(),
					isins.remove(line));
		}
		return dropped.size();
	}

	private String direct(GpwCapitalizationLine line) {
		if (!line.isin().isEmpty()) {
			return line.isin();
		}
		String isin = closes.isinOf(line.month(), line.name());
		Double close = isin == null ? null : closes.close(line.month(), isin);
		return close != null && line.fits(close) ? isin : null;
	}

	private List<String> candidates(GpwCapitalizationLine line) {
		List<String> candidates = new ArrayList<>();
		for (String isin : closes.isins(line.month())) {
			if (line.fits(closes.close(line.month(), isin))) {
				candidates.add(isin);
			}
		}
		return candidates;
	}

	private void propagate(Map<GpwCapitalizationLine, String> isins) {
		boolean changed = true;
		while (changed) {
			changed = false;
			for (Map.Entry<GpwCapitalizationLine, List<String>> entry : List.copyOf(pending.entrySet())) {
				String isin = neighbour(entry.getKey(), entry.getValue());
				if (isin != null) {
					pending.remove(entry.getKey());
					accept(isins, entry.getKey(), isin);
					changed = true;
				}
			}
		}
	}

	private String neighbour(GpwCapitalizationLine line, List<String> candidates) {
		for (YearMonth month : List.of(line.month().minusMonths(1), line.month().plusMonths(1))) {
			String isin = found.getOrDefault(month, Map.of()).get(line.name());
			if (isin != null && candidates.contains(isin)) {
				return isin;
			}
		}
		return null;
	}

	private void accept(Map<GpwCapitalizationLine, String> isins, GpwCapitalizationLine line, String isin) {
		isins.put(line, isin);
		found.computeIfAbsent(line.month(), ignored -> new HashMap<>()).put(line.name(), isin);
	}
}
