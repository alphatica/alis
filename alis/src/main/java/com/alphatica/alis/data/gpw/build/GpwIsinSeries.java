package com.alphatica.alis.data.gpw.build;

import com.alphatica.alis.data.gpw.download.GpwInstrumentName;
import com.alphatica.alis.data.gpw.download.GpwNewConnectRaw;
import com.alphatica.alis.data.gpw.download.GpwRawProblem;
import com.alphatica.alis.data.gpw.download.GpwRawRow;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

record GpwIsinSeries(String isin, List<GpwRawRow> rows, NavigableSet<Integer> newConnect) {

	GpwIsinSeries(String isin, List<GpwRawRow> rows) {
		this(isin, rows, Collections.emptyNavigableSet());
	}

	boolean isNewConnect(int time) {
		return newConnect.contains(time);
	}

	int first() {
		return rows.getFirst().time();
	}

	int last() {
		return rows.getLast().time();
	}

	GpwRawRow firstRow() {
		return rows.getFirst();
	}

	GpwRawRow lastRow() {
		return rows.getLast();
	}

	String lastName() {
		return rows.getLast().name();
	}

	List<String> names() {
		List<String> names = new ArrayList<>();
		for (GpwRawRow row : rows) {
			if (!names.contains(row.name())) {
				names.add(row.name());
			}
		}
		return names;
	}

	Optional<String> previousName() {
		String last = lastName();
		for (int index = rows.size() - 1; index >= 0; index--) {
			if (!rows.get(index).name().equals(last)) {
				return Optional.of(rows.get(index).name());
			}
		}
		return Optional.empty();
	}

	GpwRawRow rowAt(int time) {
		int low = 0;
		int high = rows.size() - 1;
		while (low <= high) {
			int middle = (low + high) >>> 1;
			int found = rows.get(middle).time();
			if (found < time) {
				low = middle + 1;
			} else if (found > time) {
				high = middle - 1;
			} else {
				return rows.get(middle);
			}
		}
		return null;
	}

	boolean isTraded() {
		return rows.stream().anyMatch(row -> row.volume() > 0 || row.turnover() > 0);
	}

	List<SortedSet<Integer>> gaps(NavigableSet<Integer> sessions) {
		List<SortedSet<Integer>> gaps = new ArrayList<>();
		for (int index = 1; index < rows.size(); index++) {
			SortedSet<Integer> missing = sessions.subSet(rows.get(index - 1).time(), false, rows.get(index).time(), false);
			if (!missing.isEmpty()) {
				gaps.add(missing);
			}
		}
		return gaps;
	}

	static NavigableSet<Integer> sessions(List<GpwIsinSeries> series) {
		NavigableSet<Integer> sessions = new TreeSet<>();
		series.stream().filter(GpwIsinSeries::isTraded).forEach(isin -> isin.rows().forEach(row -> sessions.add(row.time())));
		return sessions;
	}

	static List<GpwIsinSeries> read(Path directory, List<GpwRawProblem> problems, List<String> messages) throws IOException {
		Map<String, TreeMap<Integer, GpwRawRow>> byIsin = new TreeMap<>();
		for (GpwRawRow row : GpwRawSeriesFiles.read(directory, problems, candidate -> true)) {
			addRow(byIsin.computeIfAbsent(row.isin(), ignored -> new TreeMap<>()), row, messages);
		}
		return byIsin.entrySet().stream()
				.map(entry -> new GpwIsinSeries(entry.getKey(), withOneSpellingPerName(entry.getValue().values())))
				.toList();
	}

	static List<GpwIsinSeries> withNewConnect(List<GpwIsinSeries> main, Path newConnectDirectory, List<GpwRawProblem> problems,
											  List<String> messages) throws IOException {
		Path directory = newConnectDirectory.resolve(GpwNewConnectRaw.STOCKS);
		List<Integer> missing = GpwNewConnectRaw.missing(newConnectDirectory);
		Map<String, TreeMap<Integer, GpwRawRow>> byIsin = new HashMap<>();
		for (GpwIsinSeries series : main) {
			TreeMap<Integer, GpwRawRow> rows = new TreeMap<>();
			series.rows().forEach(row -> rows.put(row.time(), row));
			byIsin.put(series.isin(), rows);
		}
		Map<String, NavigableSet<Integer>> newConnect = new HashMap<>();
		for (GpwRawRow row : GpwRawSeriesFiles.read(directory, problems, candidate -> byIsin.containsKey(candidate.isin()))) {
			if (addRow(byIsin.get(row.isin()), row, messages)) {
				newConnect.computeIfAbsent(row.isin(), ignored -> new TreeSet<>()).add(row.time());
			}
		}
		newConnect.forEach((isin, times) -> {
			TreeMap<Integer, GpwRawRow> rows = byIsin.get(isin);
			for (int session : missing) {
				Integer before = rows.lowerKey(session);
				if (rows.containsKey(session) && before != null && times.contains(before)) {
					times.add(session);
				}
			}
		});
		return main.stream()
				.map(series -> newConnect.containsKey(series.isin()) ? new GpwIsinSeries(series.isin(),
						withOneSpellingPerName(byIsin.get(series.isin()).values()), newConnect.get(series.isin())) : series)
				.toList();
	}

	private static List<GpwRawRow> withOneSpellingPerName(Collection<GpwRawRow> rows) {
		List<GpwInstrumentName> spellings = new ArrayList<>();
		Map<String, String> spellingOf = new HashMap<>();
		List<GpwRawRow> result = new ArrayList<>(rows.size());
		for (GpwRawRow row : rows) {
			String spelling = spellingOf.computeIfAbsent(row.name(), name -> spelling(new GpwInstrumentName(name), spellings));
			result.add(spelling.equals(row.name()) ? row : row.withName(spelling));
		}
		return List.copyOf(result);
	}

	private static String spelling(GpwInstrumentName name, List<GpwInstrumentName> spellings) {
		for (GpwInstrumentName spelling : spellings) {
			if (spelling.isSameName(name)) {
				return spelling.encoded();
			}
		}
		GpwInstrumentName spelling = name.trimmed();
		spellings.add(spelling);
		return spelling.encoded();
	}

	private static boolean addRow(TreeMap<Integer, GpwRawRow> rows, GpwRawRow row, List<String> messages) {
		GpwRawRow existing = rows.putIfAbsent(row.time(), row);
		if (existing != null && !sameQuote(existing, row)) {
			messages.add("Different quotes of " + row.isin() + " on " + row.time() + " in " + existing.name() + " and " + row.name()
					+ ", kept " + existing.name());
			return false;
		}
		return true;
	}

	private static boolean sameQuote(GpwRawRow a, GpwRawRow b) {
		return a.currency().equals(b.currency()) && a.open() == b.open() && a.high() == b.high() && a.low() == b.low()
				&& a.close() == b.close() && a.changePercent() == b.changePercent() && a.volume() == b.volume()
				&& a.trades() == b.trades() && a.turnover() == b.turnover();
	}
}
