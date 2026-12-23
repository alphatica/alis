package com.alphatica.alis.data.gpw.build;

import com.alphatica.alis.data.gpw.download.GpwRawProblem;
import com.alphatica.alis.data.gpw.download.GpwRawRow;
import com.alphatica.alis.data.gpw.load.GpwEvent;
import com.alphatica.alis.data.gpw.load.GpwEvent.Kind;
import com.alphatica.alis.data.gpw.load.GpwEvent.Severity;
import com.alphatica.alis.data.gpw.load.GpwEventFile;
import com.alphatica.alis.data.gpw.load.GpwEventLog;
import com.alphatica.alis.data.gpw.load.GpwInstrument;
import com.alphatica.alis.data.time.Time;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.OptionalInt;
import java.util.SortedSet;
import java.util.TreeMap;

final class GpwBuildEvents {

	private final List<GpwEvent> events = new ArrayList<>();
	private final List<GpwEvent> problems = new ArrayList<>();

	private GpwBuildEvents() {
	}

	static void write(Path built, Path previous, List<GpwRawProblem> rawProblems, List<String> rawMessages, List<GpwEvent> buildProblems,
					  List<GpwIsinSeries> stocks, NavigableSet<Integer> sessions, List<String> removed, LocalDate today) throws IOException {
		GpwBuildEvents collector = new GpwBuildEvents();
		for (GpwRawProblem problem : rawProblems) {
			collector.error(problem.file() + " line " + problem.line() + ": " + problem.reason() + ": " + problem.text(),
					"Nothing to change: this row is left out of the data, the other rows of the file are used.");
		}
		rawMessages.forEach(message -> collector.error(message, "Nothing to change: the data uses the kept quotes, the other ones are left out."));
		buildProblems.forEach(problem -> (GpwEventLog.isState(problem.kind()) ? collector.events : collector.problems).add(problem));
		List<GpwInstrument> instruments = GpwInstrument.read(built.resolve(GpwDataBuilder.INSTRUMENTS_FILE));
		collector.adjustments(GpwInstrument.lines(built.resolve(GpwDataBuilder.ADJUSTMENTS_FILE)));
		collector.segments(instruments);
		collector.renames(instruments, stocks);
		collector.transfers(instruments, stocks);
		collector.missingSessions(instruments, stocks, sessions);
		Time day = Time.of(today);
		OptionalInt lastSession = instruments.stream().mapToInt(GpwInstrument::to).max();
		collector.removed(removed, lastSession.isPresent() ? new Time(lastSession.getAsInt()) : day);
		List<GpwEvent> log = GpwEventLog.merge(GpwEventFile.readLog(previous.resolve(GpwEventFile.FILE)), collector.events, day);
		GpwEventFile.write(built.resolve(GpwEventFile.FILE), log);
		GpwEventFile.write(built.resolve(GpwEventFile.PROBLEMS_FILE), collector.problems);
	}

	private void adjustments(List<String[]> adjustments) {
		for (String[] fields : adjustments) {
			if (fields.length < 9) {
				continue;
			}
			Time detected = fields.length > 9 && !fields[9].isEmpty() ? new Time(Integer.parseInt(fields[9])) : null;
			String dividend = fields[7].isEmpty() ? "" : ", dividend " + fields[7];
			events.add(new GpwEvent(Severity.INFO, Kind.PRICE_ADJUSTMENT, fields[0], new Time(Integer.parseInt(fields[3])), detected,
					fields[6] + " factor " + fields[4] + ", volume x" + fields[5] + dividend + " (" + fields[8] + ")", "", false));
		}
	}

	private void removed(List<String> files, Time lastSession) {
		Map<String, List<String>> byTicker = new TreeMap<>();
		for (String file : files) {
			String name = file.substring(file.lastIndexOf('/') + 1);
			String ticker = name.endsWith(GpwCsvWriter.EXTENSION) ? name.substring(0, name.length() - GpwCsvWriter.EXTENSION.length()) : name;
			byTicker.computeIfAbsent(ticker, ignored -> new ArrayList<>()).add(file);
		}
		byTicker.forEach((ticker, removedFiles) -> events.add(new GpwEvent(Severity.WARNING, Kind.DATA_FILE_REMOVED, ticker, lastSession,
				null, "Removed " + String.join(", ", removedFiles), "", false)));
	}

	private void segments(List<GpwInstrument> instruments) {
		List<GpwInstrument> stocks = instruments.stream().filter(GpwInstrument::isStock).toList();
		int firstSession = stocks.stream().mapToInt(GpwInstrument::from).min().orElse(0);
		Map<String, TreeMap<Integer, List<GpwInstrument>>> byTicker = new TreeMap<>();
		stocks.stream().sorted(Comparator.comparingInt(GpwInstrument::from))
				.forEach(instrument -> byTicker.computeIfAbsent(instrument.ticker(), ignored -> new TreeMap<>())
						.computeIfAbsent(instrument.segment(), ignored -> new ArrayList<>()).add(instrument));
		byTicker.forEach((ticker, segments) -> segments.values().forEach(segment -> {
			GpwInstrument first = segment.getFirst();
			if (first.from() > firstSession) {
				info(Kind.NEW_COMPANY, ticker, first.from(), "New company " + first.names().getFirst() + " (" + first.isin() + ")");
			}
			for (int i = 1; i < segment.size(); i++) {
				info(Kind.ISIN_CHANGE, ticker, segment.get(i).from(), "ISIN " + segment.get(i - 1).isin() + " -> " + segment.get(i).isin());
			}
		}));
	}

	private void renames(List<GpwInstrument> instruments, List<GpwIsinSeries> stocks) {
		Map<String, String> tickers = new HashMap<>();
		instruments.stream().filter(GpwInstrument::isStock).forEach(instrument -> tickers.put(instrument.isin(), instrument.ticker()));
		for (GpwIsinSeries series : stocks) {
			String ticker = tickers.get(series.isin());
			if (ticker == null) {
				continue;
			}
			for (int i = 1; i < series.rows().size(); i++) {
				GpwRawRow previous = series.rows().get(i - 1);
				GpwRawRow current = series.rows().get(i);
				if (!previous.name().equals(current.name())) {
					info(Kind.RENAME, ticker, current.time(), "Renamed " + previous.name() + " -> " + current.name() + " (" + series.isin() + ")");
				}
			}
		}
	}

	private void transfers(List<GpwInstrument> instruments, List<GpwIsinSeries> stocks) {
		Map<String, String> tickers = new HashMap<>();
		instruments.stream().filter(GpwInstrument::isStock).forEach(instrument -> tickers.put(instrument.isin(), instrument.ticker()));
		for (GpwIsinSeries series : stocks) {
			String ticker = tickers.get(series.isin());
			if (ticker != null && !series.newConnect().isEmpty()) {
				transfers(ticker, series);
			}
		}
	}

	private void transfers(String ticker, GpwIsinSeries series) {
		for (int i = 1; i < series.rows().size(); i++) {
			int time = series.rows().get(i).time();
			boolean newConnect = series.isNewConnect(time);
			if (newConnect != series.isNewConnect(series.rows().get(i - 1).time())) {
				info(newConnect ? Kind.MOVED_TO_NEWCONNECT : Kind.MOVED_TO_MAIN, ticker, time, newConnect
						? "Moved from the main market to NewConnect" : "Moved from NewConnect to the main market");
			}
		}
	}

	private void missingSessions(List<GpwInstrument> instruments, List<GpwIsinSeries> stocks, NavigableSet<Integer> sessions) {
		Map<String, String> tickers = new HashMap<>();
		instruments.stream().filter(GpwInstrument::isStock).forEach(instrument -> tickers.put(instrument.isin(), instrument.ticker()));
		for (GpwIsinSeries series : stocks) {
			String ticker = tickers.get(series.isin());
			if (ticker != null) {
				for (SortedSet<Integer> gap : series.gaps(sessions)) {
					Time first = new Time(gap.first());
					String dates = gap.size() == 1 ? first.toLocalDate().toString()
							: first.toLocalDate() + ".." + new Time(gap.last()).toLocalDate();
					String days = gap.size() == 1 ? "session on " + dates : "sessions on " + dates + " (" + gap.size() + ")";
					int next = series.rows().stream().mapToInt(GpwRawRow::time).filter(time -> time > gap.last()).findFirst().orElseThrow();
					events.add(new GpwEvent(Severity.WARNING, Kind.MISSING_SESSION, ticker, first, null,
							"No " + days + " for " + series.isin() + ", next change not used for adjustment",
							"Nothing to change: GPW history has no row of " + series.isin() + " on " + dates + ". The price change on "
									+ new Time(next).toLocalDate() + " is not used as a split or dividend adjustment, so if one happened "
									+ "that day, earlier prices are not adjusted for it.", false));
				}
			}
		}
	}

	private void info(Kind kind, String ticker, int time, String description) {
		events.add(new GpwEvent(Severity.INFO, kind, ticker, new Time(time), null, description, "", false));
	}

	private void error(String description, String help) {
		events.add(new GpwEvent(Severity.ERROR, Kind.RAW_PROBLEM, "", null, null, description, help, false));
	}
}
