package com.alphatica.alis.data.gpw.load;

import com.alphatica.alis.data.gpw.build.GpwChains;
import com.alphatica.alis.data.gpw.load.GpwEvent.Kind;
import com.alphatica.alis.data.gpw.load.GpwEvent.Severity;
import com.alphatica.alis.data.market.Delisting;
import com.alphatica.alis.data.time.Time;
import com.alphatica.alis.data.time.TimeMarketData;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

final class GpwLoadEvents {

	private static final int SUSPENSION_SESSIONS = 20;
	private static final int DELISTING_SESSIONS = 5;

	private final GpwLoadedData data;
	private final GpwHoldings holdings;
	private final String delistedFile;
	private final List<GpwEvent> events = new ArrayList<>();

	private GpwLoadEvents(GpwLoadedData data, GpwHoldings holdings, String delistedFile) {
		this.data = data;
		this.holdings = holdings;
		this.delistedFile = delistedFile;
	}

	static List<GpwEvent> collect(GpwLoadedData data, GpwHoldings holdings, String delistedFile, List<GpwEvent> loadProblems) {
		GpwLoadEvents collector = new GpwLoadEvents(data, holdings, delistedFile);
		collector.events.addAll(loadProblems);
		collector.tickerReuse();
		for (String ticker : holdings.tickers().stream().sorted().toList()) {
			List<GpwInstrument> instruments = data.stockInstruments(ticker);
			if (instruments.isEmpty()) {
				collector.noData(ticker);
			} else {
				collector.noSession(ticker, instruments);
				if (holdings.heldNow(ticker)) {
					collector.openPosition(ticker, instruments);
				}
			}
		}
		return collector.events;
	}

	static boolean closes(Delisting delisting, String ticker, int after) {
		return delisting.market().toString().equals(ticker) && delisting.time().time() > after;
	}

	private void tickerReuse() {
		Map<String, TreeMap<Integer, List<GpwInstrument>>> byTicker = new TreeMap<>();
		data.instruments.stream().filter(GpwInstrument::isStock).sorted(Comparator.comparingInt(GpwInstrument::from))
				.forEach(instrument -> byTicker.computeIfAbsent(instrument.ticker(), ignored -> new TreeMap<>())
						.computeIfAbsent(instrument.segment(), ignored -> new ArrayList<>()).add(instrument));
		byTicker.forEach((ticker, segments) -> {
			List<List<GpwInstrument>> ordered = new ArrayList<>(segments.values());
			for (int i = 0; i + 1 < ordered.size(); i++) {
				reuse(ticker, ordered.get(i), ordered.get(i + 1).getFirst().from());
			}
		});
	}

	private void reuse(String ticker, List<GpwInstrument> older, int nextStart) {
		int end = older.stream().mapToInt(GpwInstrument::to).max().orElseThrow();
		boolean closed = data.delistings.stream().anyMatch(delisting -> delisting.market().toString().equals(ticker)
				&& delisting.time().time() > end && delisting.time().time() <= nextStart);
		if (!closed) {
			Integer after = data.sessions.higher(end);
			int date = after == null ? end : after;
			events.add(new GpwEvent(Severity.ERROR, Kind.TICKER_REUSE, ticker, new Time(date), null, "Ticker " + ticker
					+ " is used again: the older company (" + String.join(", ", older.stream().map(GpwInstrument::isin).toList())
					+ ", quoted until " + end + ") has no entry in delisted.csv", "Add this line to " + delistedFile + ": " + date
					+ "," + ticker + ",<delisting price>", false));
		}
	}

	private void noData(String ticker) {
		List<GpwTransaction> trades = holdings.transactions(ticker);
		Set<GpwInstrument> candidates = null;
		for (GpwTransaction trade : trades) {
			Set<GpwInstrument> matching = data.matching(trade);
			if (candidates == null) {
				candidates = matching;
			} else {
				candidates.retainAll(matching);
			}
		}
		List<GpwInstrument> found = candidates == null ? List.of() : List.copyOf(candidates);
		String names = found.isEmpty() ? "" : "; candidates: " + String.join(", ", found.stream().map(GpwAccountLines::name).toList());
		Time first = trades.getFirst().time();
		Time last = trades.getLast().time();
		events.add(new GpwEvent(Severity.WARNING, Kind.NO_DATA, ticker, first, null, "No GPW data for ticker " + ticker + ": "
				+ trades.size() + " transactions " + first + ".." + last + names, GpwAccountLines.noData(ticker, trades, found),
				holdings.heldNow(ticker)));
	}

	private void noSession(String ticker, List<GpwInstrument> instruments) {
		for (GpwTransaction trade : holdings.transactions(ticker)) {
			int time = trade.time().time();
			if (data.sessions.isEmpty() || time > data.sessions.last()) {
				continue;
			}
			boolean quoted = instruments.stream().anyMatch(instrument -> instrument.from() <= time && time <= instrument.to()
					&& data.quote(instrument, time) != null);
			if (!quoted) {
				events.add(new GpwEvent(Severity.WARNING, Kind.NO_SESSION, ticker, trade.time(), null, String.format(Locale.US,
						"%s %s @ %s on %d, but %s has no quote that day", trade.buy() ? "BUY" : "SELL", trade.quantity(),
						trade.price(), time, ticker), noSessionHelp(ticker, trade), holdings.heldBefore(ticker, trade.time())));
			}
		}
	}

	private String noSessionHelp(String ticker, GpwTransaction trade) {
		List<GpwInstrument> candidates = List.copyOf(data.matching(trade));
		return candidates.isEmpty() ? GpwAccountLines.wrongDate(ticker, trade, data.marketData)
				: GpwAccountLines.wrongTicker(trade, candidates);
	}

	private void openPosition(String ticker, List<GpwInstrument> instruments) {
		GpwInstrument latest = instruments.stream().max(Comparator.comparingInt(GpwInstrument::from)).orElseThrow();
		TimeMarketData lastQuote = data.lastQuote(latest);
		if (lastQuote == null) {
			return;
		}
		int last = latest.to();
		int missing = data.sessions.tailSet(last, false).size();
		if (missing >= DELISTING_SESSIONS) {
			if (data.delistings.stream().noneMatch(delisting -> closes(delisting, ticker, last))) {
				potentialDelisting(ticker, latest, data.rawClose(latest, lastQuote), missing);
			}
		} else {
			potentialSuspension(ticker, latest, lastQuote);
		}
	}

	private void potentialDelisting(String ticker, GpwInstrument instrument, double lastClose, int missing) {
		int date = data.sessions.higher(instrument.to());
		List<String> candidates = continuations(instrument, lastClose);
		String found = candidates.isEmpty() ? "" : "; possibly continued as " + String.join(", ", candidates);
		events.add(new GpwEvent(Severity.WARNING, Kind.POTENTIAL_DELISTING, ticker, new Time(date), null, "No quotes since " + date + " ("
				+ missing + " sessions), last close " + lastClose + found, "If " + ticker + " was delisted, add this line to "
				+ delistedFile + ": " + date + "," + ticker + ",<delisting price> (buyout price, or 0 after bankruptcy)", true));
	}

	private List<String> continuations(GpwInstrument instrument, double lastClose) {
		List<Integer> next = data.sessions.tailSet(instrument.to(), false).stream().limit(DELISTING_SESSIONS).toList();
		List<String> found = new ArrayList<>();
		for (GpwInstrument other : data.instruments) {
			TimeMarketData first = other.isStock() && next.contains(other.from()) ? data.firstQuote(other) : null;
			if (first != null && lastClose > 0) {
				double ratio = data.rawClose(other, first) / lastClose;
				if (ratio > 0 && (GpwChains.wholeMultiple(ratio) >= 1 || GpwChains.wholeMultiple(1.0 / ratio) >= 1)) {
					found.add(other.lastName() + " (" + other.isin() + ")");
				}
			}
		}
		return found;
	}

	private void potentialSuspension(String ticker, GpwInstrument instrument, TimeMarketData lastQuote) {
		int lastTraded = lastQuote.getTime().time();
		int count = data.sessions.subSet(lastTraded, false, instrument.to(), true).size();
		if (count > SUSPENSION_SESSIONS) {
			int since = data.sessions.higher(lastTraded);
			events.add(new GpwEvent(Severity.WARNING, Kind.POTENTIAL_SUSPENSION, ticker, new Time(since), null, "No turnover for " + count
					+ " sessions since " + since + ", last price " + data.rawClose(instrument, lastQuote), "Nothing to change: " + ticker
					+ " is still listed on GPW, only without turnover. If it stops being quoted, a Potential delisting event will give "
					+ "the line for delisted.csv.", true));
		}
	}
}
