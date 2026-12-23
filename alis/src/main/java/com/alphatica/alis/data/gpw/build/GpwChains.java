package com.alphatica.alis.data.gpw.build;

import com.alphatica.alis.data.gpw.download.GpwInstrumentName;
import com.alphatica.alis.data.gpw.download.GpwRawRow;
import com.alphatica.alis.data.gpw.load.GpwEvent;
import com.alphatica.alis.data.gpw.load.GpwEvent.Kind;
import com.alphatica.alis.data.gpw.load.GpwEvent.Severity;
import com.alphatica.alis.data.time.Time;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Set;

public final class GpwChains {

	private static final Logger LOG = LogManager.getLogger(GpwChains.class);
	private static final double RATIO_TOLERANCE = 0.005;

	record Unjoined(String isin, int time, String description) {
	}

	private GpwChains() {
	}

	static List<List<GpwIsinSeries>> find(List<GpwIsinSeries> series, NavigableSet<Integer> sessions, List<String> messages,
										  List<Unjoined> unjoined) {
		Map<String, GpwIsinSeries> next = new HashMap<>();
		Set<String> joined = new HashSet<>();
		Map<Integer, List<GpwIsinSeries>> byFirst = new HashMap<>();
		for (GpwIsinSeries isin : series) {
			byFirst.computeIfAbsent(isin.first(), ignored -> new ArrayList<>()).add(isin);
		}
		for (GpwIsinSeries old : series) {
			Integer session = sessions.higher(old.last());
			List<GpwIsinSeries> candidates = session == null ? List.of() : byFirst.getOrDefault(session, List.of()).stream()
					.filter(candidate -> GpwInstrumentName.isSameName(candidate.firstRow().name(), old.lastName()))
					.toList();
			if (candidates.size() == 1 && !joined.contains(candidates.getFirst().isin())) {
				link(old, candidates.getFirst(), next, joined, messages, unjoined);
			} else if (!candidates.isEmpty()) {
				String message = "Ambiguous ISIN change after " + old.isin() + " " + old.lastName() + ": " + candidates.stream()
						.map(GpwIsinSeries::isin).toList();
				messages.add(message);
				candidates.forEach(candidate -> unjoined.add(new Unjoined(candidate.isin(), candidate.first(), message)));
			}
		}
		return assemble(series, next, joined);
	}

	private static List<List<GpwIsinSeries>> assemble(List<GpwIsinSeries> series, Map<String, GpwIsinSeries> next,
													  Set<String> joined) {
		List<List<GpwIsinSeries>> chains = new ArrayList<>();
		for (GpwIsinSeries start : series) {
			if (!joined.contains(start.isin())) {
				List<GpwIsinSeries> chain = new ArrayList<>();
				for (GpwIsinSeries link = start; link != null; link = next.get(link.isin())) {
					chain.add(link);
				}
				chains.add(chain);
			}
		}
		return chains;
	}

	public static long wholeMultiple(double value) {
		long multiple = Math.round(value);
		return multiple >= 1 && Math.abs(value / multiple - 1.0) <= RATIO_TOLERANCE ? multiple : 0;
	}

	private static void link(GpwIsinSeries old, GpwIsinSeries successor, Map<String, GpwIsinSeries> next, Set<String> joined,
							 List<String> messages, List<Unjoined> unjoined) {
		GpwRawRow first = successor.firstRow();
		double reference = first.close() / (1.0 + first.changePercent() / 100.0);
		double ratio = old.lastRow().close() > 0 ? reference / old.lastRow().close() : 0;
		boolean whole = ratio > 0 && (wholeMultiple(ratio) >= 1 || wholeMultiple(1.0 / ratio) >= 1);
		String description = String.format(Locale.US, "%s %s -> %s %s on %d, ratio %.4f", old.isin(), old.lastName(),
				successor.isin(), first.name(), first.time(), ratio);
		if (whole) {
			next.put(old.isin(), successor);
			joined.add(successor.isin());
			messages.add("Same company: " + description);
		} else {
			String message = "Not joined, ratio is not 1, n or 1/n: " + description;
			messages.add(message);
			unjoined.add(new Unjoined(successor.isin(), first.time(), message));
		}
	}

	static void removeOverlaps(Map<String, List<List<GpwIsinSeries>>> markets, List<String> messages, List<GpwEvent> problems) {
		markets.replaceAll((name, chains) -> withoutOverlaps(name, chains, messages, problems));
	}

	static GpwEvent renamed(String name, List<GpwIsinSeries> chain, String message, String help) {
		return new GpwEvent(Severity.WARNING, Kind.MARKET_RENAMED, name, new Time(chain.getFirst().first()), null, message, help, false);
	}

	static List<GpwEvent> notJoined(Map<String, List<List<GpwIsinSeries>>> markets, List<Unjoined> unjoined) {
		Map<String, String> marketOf = new HashMap<>();
		markets.forEach((name, chains) -> chains.forEach(chain -> chain.forEach(isin -> marketOf.put(isin.isin(), name))));
		Set<GpwEvent> found = new LinkedHashSet<>();
		for (Unjoined isin : unjoined) {
			found.add(new GpwEvent(Severity.WARNING, Kind.ISIN_NOT_JOINED, marketOf.getOrDefault(isin.isin(), ""), new Time(isin.time()), null,
					isin.description(), "Nothing to change: quotes from " + isin.time() + " are a separate series, so earlier prices are "
					+ "not adjusted for this ISIN change.", false));
		}
		return List.copyOf(found);
	}

	private static List<List<GpwIsinSeries>> withoutOverlaps(String name, List<List<GpwIsinSeries>> chains, List<String> messages,
															 List<GpwEvent> problems) {
		List<List<GpwIsinSeries>> sorted = new ArrayList<>(chains);
		sorted.sort(Comparator.comparingInt(chain -> chain.getFirst().first()));
		List<List<GpwIsinSeries>> kept = new ArrayList<>();
		for (List<GpwIsinSeries> chain : sorted) {
			if (!kept.isEmpty() && chain.getFirst().first() <= kept.getLast().getLast().last()) {
				String message = "Overlapping " + name + ": " + isins(chain) + " skipped, overlaps " + isins(kept.getLast());
				messages.add(message);
				problems.add(new GpwEvent(Severity.ERROR, Kind.SERIES_SKIPPED, name, new Time(chain.getFirst().first()), null, message,
						"Nothing to change in your files: quotes of " + isins(chain) + " are left out of the data, because market " + name
								+ " already has " + isins(kept.getLast()) + " then.", false));
				LOG.warn(message);
			} else {
				kept.add(chain);
			}
		}
		return kept;
	}

	static List<String> isins(List<GpwIsinSeries> chain) {
		return chain.stream().map(GpwIsinSeries::isin).toList();
	}
}
