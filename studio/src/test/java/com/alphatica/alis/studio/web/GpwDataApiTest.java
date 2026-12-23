package com.alphatica.alis.studio.web;

import com.alphatica.alis.data.gpw.load.GpwEvent;
import com.alphatica.alis.data.gpw.load.GpwEvent.Kind;
import com.alphatica.alis.data.gpw.load.GpwEvent.Severity;
import com.alphatica.alis.data.time.Time;
import com.alphatica.alis.studio.logic.table.Column;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GpwDataApiTest {

	private static final List<GpwEvent> EVENTS = List.of(
			new GpwEvent(Severity.ERROR, Kind.RAW_PROBLEM, "", null, null, "raw/stocks/X.csv line 2: broken", "", false),
			new GpwEvent(Severity.INFO, Kind.PRICE_ADJUSTMENT, "pko", new Time(20261211), new Time(20261214), "DIVIDEND factor 0.95", "",
					true),
			new GpwEvent(Severity.WARNING, Kind.POTENTIAL_DELISTING, "gon", new Time(20261201), null, "No quotes", "Add line", true));

	@Test
	void shouldShowEventsAsTableRows() {
		Table table = GpwDataApi.eventTable(EVENTS);

		assertEquals(GpwDataApi.EVENT_COLUMNS, table.columns());
		assertEquals(List.of("Detected", "Kind", "Date", "Severity", "Ticker", "Held", "Description", "Help"),
				table.columns().stream().map(Column::title).toList());
		assertEquals(Arrays.asList(null, "Raw problem", null, "Error", "", "", "raw/stocks/X.csv line 2: broken", ""),
				Arrays.asList(table.rows().get(0)));
		assertEquals(Arrays.asList(20261214, "Price adjustment", 20261211, "Info", "pko", "yes", "DIVIDEND factor 0.95", ""),
				Arrays.asList(table.rows().get(1)));
	}

	@Test
	void shouldFilterByTickerIgnoringCase() {
		Table table = GpwDataApi.byTicker(GpwDataApi.eventTable(EVENTS), " PKO ");

		assertEquals(1, table.rows().size());
		assertEquals("pko", table.rows().getFirst()[4]);
		assertEquals(3, GpwDataApi.byTicker(GpwDataApi.eventTable(EVENTS), "").rows().size());
		assertEquals("No events. Load GPW data first.", GpwDataApi.eventTable(List.of()).emptyMessage());
	}

	@Test
	void shouldNameKindsAndSeveritiesInWords() {
		List<GpwEvent> events = List.of(
				new GpwEvent(Severity.WARNING, Kind.POTENTIAL_SUSPENSION, "a", null, null, "", "", false),
				new GpwEvent(Severity.INFO, Kind.ISIN_CHANGE, "b", null, null, "", "", false),
				new GpwEvent(Severity.ERROR, Kind.TICKER_REUSE, "c", null, null, "", "", false),
				new GpwEvent(Severity.WARNING, Kind.DATA_FILE_REMOVED, "d", null, null, "", "", false));

		List<List<Object>> cells = GpwDataApi.eventTable(events).rows().stream().map(row -> List.of(row[3], row[1])).toList();

		assertEquals(List.of(List.of("Warning", "Potential suspension"), List.of("Info", "ISIN change"),
				List.of("Error", "Ticker reuse"), List.of("Warning", "Data file removed")), cells);
	}
}
