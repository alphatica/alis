package com.alphatica.alis.data.gpw.load;

import com.alphatica.alis.data.market.Delisting;
import com.alphatica.alis.data.market.Market;
import com.alphatica.alis.data.market.MarketData;
import com.alphatica.alis.data.market.MarketName;
import com.alphatica.alis.data.time.Time;
import com.alphatica.alis.data.time.TimeMarketData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Set;
import java.util.TreeSet;

import static com.alphatica.alis.data.layer.Layer.CLOSE;
import static com.alphatica.alis.data.layer.Layer.HIGH;
import static com.alphatica.alis.data.layer.Layer.LOW;

final class GpwLoadedData {

	private static final double PRICE_PRECISION = 0.00005 + 1e-9;

	final MarketData marketData;
	final List<GpwInstrument> instruments;
	final List<Delisting> delistings;
	final NavigableSet<Integer> sessions = new TreeSet<>();
	private final Map<String, List<double[]>> factors = new HashMap<>();

	GpwLoadedData(MarketData marketData, List<GpwInstrument> instruments, List<String[]> adjustments, List<Delisting> delistings) {
		this.marketData = marketData;
		this.instruments = instruments;
		this.delistings = delistings;
		marketData.getTimes().forEach(time -> sessions.add(time.time()));
		for (String[] fields : adjustments) {
			if (fields.length > 4) {
				factors.computeIfAbsent(fields[0] + "," + fields[1], ignored -> new ArrayList<>())
						.add(new double[]{Integer.parseInt(fields[3]), Double.parseDouble(fields[4])});
			}
		}
	}

	List<GpwInstrument> stockInstruments(String ticker) {
		return instruments.stream().filter(instrument -> instrument.isStock() && instrument.ticker().equals(ticker)).toList();
	}

	TimeMarketData quote(GpwInstrument instrument, int time) {
		Market market = marketData.getMarket(new MarketName(instrument.ticker()), new Time(time));
		TimeMarketData data = market == null ? null : market.getAtOrPrevious(new Time(time));
		return data != null && data.getTime().time() == time ? data : null;
	}

	TimeMarketData lastQuote(GpwInstrument instrument) {
		Market market = marketData.getMarket(new MarketName(instrument.ticker()), new Time(instrument.to()));
		TimeMarketData data = market == null ? null : market.getAtOrPrevious(new Time(instrument.to()));
		return data != null && data.getTime().time() >= instrument.from() ? data : null;
	}

	TimeMarketData firstQuote(GpwInstrument instrument) {
		Market market = marketData.getMarket(new MarketName(instrument.ticker()), new Time(instrument.from()));
		TimeMarketData data = market == null ? null : market.getAtOrNext(new Time(instrument.from()));
		return data != null && data.getTime().time() <= instrument.to() ? data : null;
	}

	Set<GpwInstrument> matching(GpwTransaction trade) {
		Set<GpwInstrument> matching = new LinkedHashSet<>();
		for (GpwInstrument instrument : instruments) {
			if (instrument.isStock() && tradedIn(instrument, trade)) {
				matching.add(instrument);
			}
		}
		return matching;
	}

	boolean tradedIn(GpwInstrument instrument, GpwTransaction trade) {
		int time = trade.time().time();
		TimeMarketData quote = instrument.from() <= time && time <= instrument.to() ? quote(instrument, time) : null;
		return quote != null && tradedAt(instrument, quote, trade.price());
	}

	double rawClose(GpwInstrument instrument, TimeMarketData data) {
		return data.getData(CLOSE, 0) / laterFactors(instrument, data.getTime().time());
	}

	boolean tradedAt(GpwInstrument instrument, TimeMarketData data, double rawPrice) {
		double price = rawPrice * laterFactors(instrument, data.getTime().time());
		return data.getData(LOW, 0) - PRICE_PRECISION <= price && price <= data.getData(HIGH, 0) + PRICE_PRECISION;
	}

	private double laterFactors(GpwInstrument instrument, int time) {
		double product = 1;
		for (double[] event : factors.getOrDefault(instrument.ticker() + "," + instrument.segment(), List.of())) {
			if (event[0] > time) {
				product *= event[1];
			}
		}
		return product;
	}
}
