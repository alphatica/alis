package com.alphatica.alis.data.gpw.load;

import com.alphatica.alis.data.StandardMarketData;
import com.alphatica.alis.data.gpw.load.GpwEvent.Kind;
import com.alphatica.alis.data.gpw.load.GpwEvent.Severity;
import com.alphatica.alis.data.market.Delisting;
import com.alphatica.alis.data.market.Market;
import com.alphatica.alis.data.market.MarketType;
import com.alphatica.alis.data.time.Time;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.NavigableSet;
import java.util.Optional;
import java.util.TreeSet;

final class GpwDelistingProblems {

	private final Path file;
	private final StandardMarketData marketData;
	private final GpwSegments segments;
	private final NavigableSet<Time> sessions;

	GpwDelistingProblems(Path file, StandardMarketData marketData, GpwSegments segments) {
		this.file = file;
		this.marketData = marketData;
		this.segments = segments;
		this.sessions = new TreeSet<>(marketData.getTimes());
	}

	List<Delisting> accepted(List<GpwEvent> problems) {
		DelistingFile delistings = DelistingLoader.loadWithProblems(file);
		for (DelistingProblem problem : delistings.problems()) {
			problems.add(problem("", DelistingLoader.DELISTED_FILE + " line " + problem.line() + ": " + problem.reason() + ": "
					+ problem.text(), "Fix line " + problem.line() + " in " + file + ": each line is date,ticker,price - the first "
					+ "session without quotes (YYYYMMDD), the market name and the price per share (buyout price, or 0 after bankruptcy)."));
		}
		List<Delisting> accepted = new ArrayList<>();
		for (Delisting delisting : delistings.delistings()) {
			Optional<GpwEvent> problem = check(delisting);
			if (problem.isPresent()) {
				problems.add(problem.get());
			} else {
				accepted.add(delisting);
			}
		}
		return accepted;
	}

	private Optional<GpwEvent> check(Delisting delisting) {
		String ticker = delisting.market().toString();
		Time time = delisting.time();
		String entry = DelistingLoader.DELISTED_FILE + ": " + ticker + " " + time;
		Market market = marketData.getMarket(delisting.market());
		if (market == null) {
			return Optional.of(problem(ticker, entry + ": unknown market, skipped", unknownMarket(ticker, time)));
		}
		List<GpwSegments.Range> ranges = segments.of(market.getType(), delisting.market());
		if (ranges.isEmpty()) {
			ranges = marketData.listMarkets(segment -> segment.getName().equals(delisting.market())).stream()
					.filter(segment -> !segment.getTimes().isEmpty())
					.map(segment -> new GpwSegments.Range(segment.getTimes().getFirst(), segment.getTimes().getLast()))
					.toList();
		}
		for (GpwSegments.Range range : ranges) {
			if (range.contains(time)) {
				return Optional.of(problem(ticker, entry + ": contradicts data, quoted " + range.from() + ".." + range.to() + ", skipped",
						stillQuoted(ticker, time, range.to())));
			}
		}
		if (ranges.stream().noneMatch(range -> range.to().isBefore(time))) {
			Optional<Time> first = ranges.stream().map(GpwSegments.Range::from).min(Comparator.naturalOrder());
			return Optional.of(problem(ticker, entry + ": before the first session, skipped", notQuotedYet(ticker, time, first)));
		}
		return Optional.empty();
	}

	private String unknownMarket(String ticker, Time time) {
		Time previous = sessions.lower(time);
		if (previous == null) {
			return "Remove the line for " + time + " of " + ticker + " from " + file + ": the GPW data starts later"
					+ (sessions.isEmpty() ? "." : ", on " + sessions.first() + ".");
		}
		List<String> candidates = endingOn(previous, ticker);
		if (candidates.isEmpty()) {
			return "In " + file + " fix the line for " + time + ": " + ticker + " is not a GPW market and no company was last quoted on "
					+ previous + ", the session before. Use the market name from Data → Markets and the first session after its last quote.";
		}
		return changeTicker(ticker, time, candidates, previous) + ": " + ticker + " is not a GPW market.";
	}

	private String stillQuoted(String ticker, Time time, Time lastQuote) {
		Time previous = sessions.lower(time);
		List<String> candidates = previous == null ? List.of() : endingOn(previous, ticker);
		if (!candidates.isEmpty()) {
			return changeTicker(ticker, time, candidates, previous) + ": " + ticker + " is quoted until " + lastQuote + ".";
		}
		Time after = sessions.higher(lastQuote);
		if (after == null) {
			return "Remove the line for " + time + " of " + ticker + " from " + file + ": " + ticker + " is still quoted, last session "
					+ lastQuote + ".";
		}
		return "In " + file + " change the date in the line for " + ticker + " from " + time + " to " + after + ": " + ticker
				+ " is quoted until " + lastQuote + ".";
	}

	private String notQuotedYet(String ticker, Time time, Optional<Time> first) {
		Time previous = sessions.lower(time);
		List<String> candidates = previous == null ? List.of() : endingOn(previous, ticker);
		String quoted = first.map(from -> ticker + " is first quoted on " + from).orElse(ticker + " has no quotes");
		if (!candidates.isEmpty()) {
			return changeTicker(ticker, time, candidates, previous) + ": " + quoted + ".";
		}
		return "Remove the line for " + time + " of " + ticker + " from " + file + ": " + quoted + ", so the line closes nothing.";
	}

	private List<String> endingOn(Time session, String ticker) {
		return segments.endingOn(MarketType.STOCK, session).stream().filter(name -> !name.equals(ticker)).toList();
	}

	private String changeTicker(String ticker, Time time, List<String> candidates, Time previous) {
		return "In " + file + " change " + ticker + " to " + (candidates.size() == 1 ? candidates.getFirst()
				: "one of " + String.join(", ", candidates)) + " in the line for " + time + " (last quoted on " + previous + ")";
	}

	private static GpwEvent problem(String ticker, String description, String help) {
		return new GpwEvent(Severity.ERROR, Kind.DELISTING_PROBLEM, ticker, null, null, description, help, false);
	}
}
