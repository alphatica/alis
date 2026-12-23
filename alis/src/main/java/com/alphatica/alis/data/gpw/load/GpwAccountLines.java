package com.alphatica.alis.data.gpw.load;

import com.alphatica.alis.data.market.MarketData;
import com.alphatica.alis.data.market.MarketType;
import com.alphatica.alis.data.time.Time;

import java.util.List;
import java.util.OptionalInt;

final class GpwAccountLines {

	private GpwAccountLines() {
	}

	static String noData(String ticker, List<GpwTransaction> trades, List<GpwInstrument> candidates) {
		if (candidates.isEmpty()) {
			return "In account.csv change ticker " + ticker + " to the GPW ticker of this company (Data → Markets) in these lines:\n"
					+ String.join("\n", trades.stream().map(GpwTransaction::row).toList());
		}
		return withCandidates("Replace the " + ticker + " lines in account.csv with the lines of the right company.", trades, candidates);
	}

	static String wrongTicker(GpwTransaction trade, List<GpwInstrument> candidates) {
		return withCandidates("Replace this line in account.csv with the line of the right company:\n" + trade.row(), List.of(trade),
				candidates);
	}

	static String wrongDate(String ticker, GpwTransaction trade, MarketData marketData) {
		int time = trade.time().time();
		return "In account.csv fix the date of this line, " + ticker + " has no quote on " + time + nearestQuotes(marketData, ticker, time)
				+ ":\n" + trade.row();
	}

	static String withTicker(String row, String ticker) {
		int first = row.indexOf(',');
		int second = first < 0 ? -1 : row.indexOf(',', first + 1);
		int third = second < 0 ? -1 : row.indexOf(',', second + 1);
		return third < 0 ? row : row.substring(0, second + 1) + ticker + row.substring(third);
	}

	static String name(GpwInstrument instrument) {
		return instrument.lastName() + " (" + instrument.isin() + ")";
	}

	private static String withCandidates(String intro, List<GpwTransaction> trades, List<GpwInstrument> candidates) {
		StringBuilder help = new StringBuilder(intro);
		for (GpwInstrument candidate : candidates) {
			help.append("\n\nIf ").append(name(candidate)).append(':');
			trades.forEach(trade -> help.append('\n').append(withTicker(trade.row(), candidate.ticker())));
		}
		return help.toString();
	}

	private static String nearestQuotes(MarketData marketData, String ticker, int time) {
		List<Integer> quotes = marketData.listMarkets(market -> market.getType() == MarketType.STOCK
						&& market.getName().toString().equals(ticker)).stream()
				.flatMap(market -> market.getTimes().stream())
				.map(Time::time)
				.toList();
		OptionalInt before = quotes.stream().mapToInt(Integer::intValue).filter(quote -> quote < time).max();
		OptionalInt after = quotes.stream().mapToInt(Integer::intValue).filter(quote -> quote > time).min();
		if (before.isPresent() && after.isPresent()) {
			return " (nearest quotes " + before.getAsInt() + " and " + after.getAsInt() + ")";
		}
		if (before.isPresent()) {
			return " (last quote " + before.getAsInt() + ")";
		}
		return after.isPresent() ? " (first quote " + after.getAsInt() + ")" : "";
	}
}
