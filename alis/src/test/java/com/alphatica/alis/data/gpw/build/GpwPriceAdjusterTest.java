package com.alphatica.alis.data.gpw.build;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.NavigableSet;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpwPriceAdjusterTest {

	@Test
	void scalesOlderPricesAndVolumeWhenReportedChangeDoesNotMatch() {
		List<GpwQuoteRow> rows = flatSeries(300, 100.0, 1000);
		// Session 150 opens after a 1:2 split: price halves but the reported change stays at zero.
		for (int i = 150; i < rows.size(); i++) {
			rows.set(i, priced(rows.get(i), 50.0, 0.0, 2000));
		}
		GpwAdjustedSeries series = new GpwPriceAdjuster(rows).adjust();

		assertEquals(1, series.report().applied());
		assertEquals(0, series.report().ignored());
		assertEquals(50.0, series.rows().get(149).close(), 1e-9);
		assertEquals(2000, series.rows().get(149).volume(), 1e-9);
		assertEquals(50.0, series.rows().get(150).close(), 1e-9);
		assertEquals(2000, series.rows().get(150).volume(), 1e-9);
	}

	@Test
	void leavesPricesAloneWhenReportedChangeIsUnreliable() {
		// Every session disagrees, as in the nineties - nothing may be adjusted.
		List<GpwQuoteRow> rows = new ArrayList<>();
		for (int i = 0; i < 300; i++) {
			rows.add(new GpwQuoteRow(20000101 + i, "PL", "PLN", 100, 100, 100, 100, 5.0, 1000, 100));
		}
		GpwAdjustedSeries series = new GpwPriceAdjuster(rows).adjust();

		assertEquals(0, series.report().applied());
		assertTrue(series.report().ignored() > 200);
		assertEquals(100.0, series.rows().getFirst().close(), 1e-9);
	}

	@Test
	void reportsSplitInShortSeriesAsPendingWithoutAdjusting() {
		List<GpwQuoteRow> rows = flatSeries(50, 100.0, 1000);
		for (int i = 25; i < rows.size(); i++) {
			rows.set(i, priced(rows.get(i), 20.0, 0.0, 5000));
		}
		GpwAdjustedSeries series = new GpwPriceAdjuster(rows).adjust();

		assertEquals(0, series.report().applied());
		assertEquals(List.of(new GpwAdjustmentReport.Pending(rows.get(25).time(), "PL", 0.2, 48)), series.report().pending());
		assertEquals(100.0, series.rows().get(24).close(), 1e-9);
	}

	@Test
	void doesNotReportPendingWhenEnoughSessionsOrUnreliableNeighbourhood() {
		List<GpwQuoteRow> longSeries = flatSeries(300, 100.0, 1000);
		for (int i = 150; i < longSeries.size(); i++) {
			longSeries.set(i, priced(longSeries.get(i), 50.0, 0.0, 2000));
		}
		List<GpwQuoteRow> unreliable = new ArrayList<>();
		for (int i = 0; i < 50; i++) {
			unreliable.add(new GpwQuoteRow(20000101 + i, "PL", "PLN", 100, 100, 100, 100, 5.0, 1000, 100));
		}

		assertTrue(new GpwPriceAdjuster(longSeries).adjust().report().pending().isEmpty());
		assertTrue(new GpwPriceAdjuster(unreliable).adjust().report().pending().isEmpty());
	}

	@Test
	void reportsPendingForTwoRowSeries() {
		List<GpwQuoteRow> rows = flatSeries(2, 100.0, 1000);
		rows.set(1, priced(rows.get(1), 50.0, 0.0, 2000));

		assertEquals(List.of(new GpwAdjustmentReport.Pending(rows.get(1).time(), "PL", 0.5, 0)),
				new GpwPriceAdjuster(rows).adjust().report().pending());
	}

	@Test
	void acceptsReverseSplitWithRoundedPrices() {
		// IFCAPITAL merged 1:21 on 2024-04-05: 0.2520 became 5.3000, which is 21.03 after rounding.
		List<GpwQuoteRow> rows = flatSeries(300, 0.252, 1000);
		for (int i = 150; i < rows.size(); i++) {
			rows.set(i, priced(rows.get(i), 5.3, 0.0, 1000));
		}
		GpwAdjustedSeries series = new GpwPriceAdjuster(rows).adjust();

		assertEquals(1, series.report().applied());
		assertEquals(5.3, series.rows().get(149).close(), 1e-9);
	}

	@Test
	void keepsFractionalVolumeBeforeReverseSplit() {
		List<GpwQuoteRow> rows = flatSeries(300, 0.25, 1);
		for (int i = 150; i < rows.size(); i++) {
			rows.set(i, priced(rows.get(i), 5.0, 0.0, 1));
		}
		GpwAdjustedSeries series = new GpwPriceAdjuster(rows).adjust();

		assertEquals(1, series.report().applied());
		assertEquals(0.05, series.rows().get(149).volume(), 1e-12);
	}

	@Test
	void ignoresChangeAfterMissingSession() {
		List<GpwQuoteRow> all = flatSeries(300, 100.0, 1000);
		for (int i = 150; i < all.size(); i++) {
			all.set(i, priced(all.get(i), 95.0, i == 150 ? -5.0 : 0.0, 1000));
		}
		NavigableSet<Integer> sessions = new TreeSet<>(all.stream().map(GpwQuoteRow::time).toList());
		List<GpwQuoteRow> rows = new ArrayList<>(all);
		rows.remove(150);

		GpwAdjustedSeries withCalendar = new GpwPriceAdjuster(rows, sessions).adjust();
		GpwAdjustedSeries withoutCalendar = new GpwPriceAdjuster(rows).adjust();

		assertEquals(0, withCalendar.report().applied());
		assertEquals(0, withCalendar.report().ignored());
		assertEquals(100.0, withCalendar.rows().getFirst().close(), 1e-9);
		assertEquals(1, withoutCalendar.report().applied());
		assertEquals(95.0, withoutCalendar.rows().getFirst().close(), 1e-9);
	}

	private static List<GpwQuoteRow> flatSeries(int size, double price, double volume) {
		List<GpwQuoteRow> rows = new ArrayList<>();
		for (int i = 0; i < size; i++) {
			rows.add(new GpwQuoteRow(20200101 + i, "PL", "PLN", price, price, price, price, 0.0, volume, price * volume / 1000));
		}
		return rows;
	}

	private static GpwQuoteRow priced(GpwQuoteRow row, double price, double change, double volume) {
		return new GpwQuoteRow(row.time(), row.isin(), row.currency(), price, price, price, price, change, volume, row.turnover());
	}
}
