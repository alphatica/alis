package com.alphatica.alis.data.gpw.build;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

record GpwEventType(Kind type, Source source) {

	private static final double SHARES_TOLERANCE = 0.01;

	enum Kind {
		SPLIT, REVERSE_SPLIT, DIVIDEND, RIGHTS_OR_OTHER
	}

	enum Source {
		SHARES, FACTOR
	}

	static GpwEventType of(GpwPriceEvent event, GpwFundamentals fundamentals, List<GpwPriceEvent> isinEvents) {
		GpwFundamental before = fundamentals.before(event.isin(), event.time()).orElse(null);
		GpwFundamental after = fundamentals.from(event.isin(), event.time()).orElse(null);
		if (before == null || after == null || !(before.shares() > 0) || !(after.shares() > 0)
				|| between(isinEvents, before.asOf(), after.asOf()) != 1) {
			return byFactor(event.factor());
		}
		double ratio = after.shares() / before.shares();
		if (Math.abs(ratio - 1) <= SHARES_TOLERANCE) {
			return new GpwEventType(Kind.DIVIDEND, Source.SHARES);
		}
		if (Math.abs(ratio * event.factor() - 1) <= SHARES_TOLERANCE) {
			return new GpwEventType(event.factor() < 1 ? Kind.SPLIT : Kind.REVERSE_SPLIT, Source.SHARES);
		}
		return new GpwEventType(Kind.RIGHTS_OR_OTHER, Source.SHARES);
	}

	static List<GpwDailyIndicators.Split> classify(List<GpwPriceEvent> events, GpwFundamentals fundamentals,
												   BiConsumer<GpwPriceEvent, GpwEventType> onType) {
		List<GpwDailyIndicators.Split> splits = new ArrayList<>();
		for (GpwPriceEvent event : events) {
			List<GpwPriceEvent> sameIsin = events.stream().filter(other -> other.isin().equals(event.isin())).toList();
			GpwEventType type = of(event, fundamentals, sameIsin);
			onType.accept(event, type);
			if (type.changesShares()) {
				splits.add(new GpwDailyIndicators.Split(event.isin(), event.time(), event.factor()));
			}
		}
		return splits;
	}

	boolean changesShares() {
		return type == Kind.SPLIT || type == Kind.REVERSE_SPLIT;
	}

	boolean isDividend() {
		return type == Kind.DIVIDEND;
	}

	private static long between(List<GpwPriceEvent> events, int after, int upTo) {
		return events.stream().filter(event -> event.time() > after && event.time() <= upTo).count();
	}

	private static GpwEventType byFactor(double factor) {
		if (factor < 1 && GpwChains.wholeMultiple(1.0 / factor) >= 2) {
			return new GpwEventType(Kind.SPLIT, Source.FACTOR);
		}
		if (factor > 1 && GpwChains.wholeMultiple(factor) >= 2) {
			return new GpwEventType(Kind.REVERSE_SPLIT, Source.FACTOR);
		}
		return new GpwEventType(Kind.DIVIDEND, Source.FACTOR);
	}
}
