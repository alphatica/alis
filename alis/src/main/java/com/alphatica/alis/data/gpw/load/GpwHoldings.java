package com.alphatica.alis.data.gpw.load;

import com.alphatica.alis.data.time.Time;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class GpwHoldings {

	private final Map<String, List<GpwTransaction>> transactions = new HashMap<>();

	GpwHoldings(List<GpwTransaction> all) {
		for (GpwTransaction transaction : all) {
			transactions.computeIfAbsent(transaction.ticker(), ignored -> new ArrayList<>()).add(transaction);
		}
	}

	boolean heldBefore(String ticker, Time time) {
		double quantity = 0;
		for (GpwTransaction transaction : transactions(ticker)) {
			if (transaction.time().isBefore(time)) {
				quantity += signed(transaction);
			}
		}
		return quantity > 1e-9;
	}

	boolean heldNow(String ticker) {
		return transactions(ticker).stream().mapToDouble(GpwHoldings::signed).sum() > 1e-9;
	}

	Set<String> tickers() {
		return transactions.keySet();
	}

	List<GpwTransaction> transactions(String ticker) {
		return transactions.getOrDefault(ticker, List.of());
	}

	private static double signed(GpwTransaction transaction) {
		return transaction.buy() ? transaction.quantity() : -transaction.quantity();
	}
}
