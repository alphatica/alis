package com.alphatica.alis.data.gpw.load;

import com.alphatica.alis.data.gpw.load.GpwEvent.Kind;
import com.alphatica.alis.data.market.Delisting;
import com.alphatica.alis.data.time.Time;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

final class GpwBuildEventHelp {

	private static final Pattern RENAMED = Pattern.compile("Renamed \\[([^]]*)] from (\\S+) to (\\S+), overlaps \\[([^]]*)]");
	private static final Pattern ISIN = Pattern.compile("\\b[A-Z]{2}[A-Z0-9]{9}\\d\\b");

	private final GpwLoadedData data;
	private final GpwHoldings holdings;
	private final String delistedFile;
	private final List<GpwEvent> loadEvents;

	GpwBuildEventHelp(GpwLoadedData data, GpwHoldings holdings, String delistedFile, List<GpwEvent> loadEvents) {
		this.data = data;
		this.holdings = holdings;
		this.delistedFile = delistedFile;
		this.loadEvents = loadEvents;
	}

	GpwEvent complete(GpwEvent event) {
		return switch (event.kind()) {
			case MARKET_RENAMED -> renamed(event);
			case DATA_FILE_REMOVED -> withHelp(event, removed(event.ticker()), event.detected());
			case ISIN_NOT_JOINED -> withHelp(event, notJoined(event), event.detected());
			default -> event;
		};
	}

	private static GpwEvent withHelp(GpwEvent event, String help, Time detected) {
		return help.equals(event.help()) && Objects.equals(detected, event.detected()) ? event : new GpwEvent(event.severity(),
				event.kind(), event.ticker(), event.time(), detected, event.description(), help, event.held());
	}

	private GpwEvent renamed(GpwEvent event) {
		Matcher matcher = RENAMED.matcher(event.description());
		if (!matcher.matches()) {
			return event;
		}
		List<String> isins = List.of(matcher.group(1).split(", "));
		String oldName = matcher.group(2);
		String newName = matcher.group(3);
		List<GpwInstrument> chain = data.stockInstruments(newName).stream().filter(instrument -> isins.contains(instrument.isin())).toList();
		if (chain.isEmpty()) {
			return event;
		}
		int from = chain.stream().mapToInt(GpwInstrument::from).min().orElseThrow();
		int to = chain.stream().mapToInt(GpwInstrument::to).max().orElseThrow();
		Integer after = data.sessions.higher(to);
		int closes = after == null ? to : after;
		List<GpwTransaction> trades = holdings.transactions(oldName).stream()
				.filter(trade -> from <= trade.time().time() && trade.time().time() <= to && tradedIn(chain, trade)
						&& !tradedIn(data.stockInstruments(oldName), trade))
				.toList();
		List<Delisting> delistings = data.delistings.stream()
				.filter(delisting -> delisting.market().toString().equals(oldName) && delisting.time().time() > from
						&& delisting.time().time() <= closes)
				.toList();
		if (trades.isEmpty() && delistings.isEmpty()) {
			return withHelp(event, "Nothing to change: account.csv and delisted.csv have no " + oldName + " lines for " + matcher.group(1)
					+ " (" + from + ".." + to + "). Its quotes are in market " + newName + ", " + oldName + " is " + matcher.group(4) + ".",
					event.detected());
		}
		List<String> parts = new ArrayList<>();
		if (!trades.isEmpty()) {
			parts.add("Replace the " + oldName + " lines from " + from + ".." + to + " in account.csv with:\n" + String.join("\n",
					trades.stream().map(trade -> GpwAccountLines.withTicker(trade.row(), newName)).toList()));
		}
		delistings.forEach(delisting -> parts.add("In " + delistedFile + " change " + oldName + " to " + newName + " in the line for "
				+ delisting.time() + "."));
		return withHelp(event, String.join("\n\n", parts), null);
	}

	private boolean tradedIn(List<GpwInstrument> instruments, GpwTransaction trade) {
		return instruments.stream().anyMatch(instrument -> data.tradedIn(instrument, trade));
	}

	private String removed(String ticker) {
		List<String> fixes = new ArrayList<>(helps(Kind.NO_DATA, ticker));
		fixes.addAll(helps(Kind.DELISTING_PROBLEM, ticker));
		if (!fixes.isEmpty()) {
			return String.join("\n\n", fixes);
		}
		boolean used = !holdings.transactions(ticker).isEmpty()
				|| data.delistings.stream().anyMatch(delisting -> delisting.market().toString().equals(ticker));
		return used ? "Nothing to change: " + ticker + " still has quotes for its lines in account.csv and delisted.csv."
				: "Nothing to change: account.csv and delisted.csv do not use " + ticker + ".";
	}

	private List<String> helps(Kind kind, String ticker) {
		return loadEvents.stream().filter(event -> event.kind() == kind && event.ticker().equals(ticker)).map(GpwEvent::help).toList();
	}

	private String notJoined(GpwEvent event) {
		Matcher matcher = ISIN.matcher(event.description());
		if (!matcher.find()) {
			return event.help();
		}
		String oldIsin = matcher.group();
		Set<String> oldTickers = data.instruments.stream().filter(instrument -> instrument.isin().equals(oldIsin))
				.map(GpwInstrument::ticker).collect(Collectors.toSet());
		List<String> fixes = loadEvents.stream()
				.filter(found -> (found.kind() == Kind.TICKER_REUSE || found.kind() == Kind.POTENTIAL_DELISTING)
						&& oldTickers.contains(found.ticker()) && event.time().equals(found.time()))
				.map(GpwEvent::help)
				.toList();
		return fixes.isEmpty() ? event.help() : String.join("\n\n", fixes);
	}
}
