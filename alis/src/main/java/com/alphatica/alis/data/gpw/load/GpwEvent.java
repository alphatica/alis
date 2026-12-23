package com.alphatica.alis.data.gpw.load;

import com.alphatica.alis.data.time.Time;

public record GpwEvent(Severity severity, Kind kind, String ticker, Time time, Time detected, String description, String help,
					   boolean held) {

	public enum Severity {
		ERROR, WARNING, INFO
	}

	public enum Kind {
		PRICE_ADJUSTMENT, NEW_COMPANY, RENAME, ISIN_CHANGE, RAW_PROBLEM, DELISTING_PROBLEM, TICKER_REUSE, NO_DATA, NO_SESSION,
		POTENTIAL_SUSPENSION, POTENTIAL_DELISTING, EVENTS_MISSING, DATA_FILE_REMOVED, MISSING_SESSION, SERIES_SKIPPED,
		ISIN_NOT_JOINED, MARKET_RENAMED, ADJUSTMENT_PENDING, MOVED_TO_MAIN, MOVED_TO_NEWCONNECT, NEWCONNECT_MISSING
	}
}
