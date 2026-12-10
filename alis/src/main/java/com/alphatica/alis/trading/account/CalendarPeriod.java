package com.alphatica.alis.trading.account;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Period;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjuster;
import java.time.temporal.TemporalAdjusters;

public enum CalendarPeriod {
	YEAR(TemporalAdjusters.firstDayOfYear(), Period.ofYears(1)),
	QUARTER(date -> date.with(IsoFields.DAY_OF_QUARTER, 1), Period.ofMonths(3)),
	MONTH(TemporalAdjusters.firstDayOfMonth(), Period.ofMonths(1)),
	WEEK(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY), Period.ofWeeks(1));

	private final TemporalAdjuster start;
	private final Period length;

	CalendarPeriod(TemporalAdjuster start, Period length) {
		this.start = start;
		this.length = length;
	}

	public LocalDate start(LocalDate date) {
		return date.with(start);
	}

	public LocalDate next(LocalDate periodStart) {
		return periodStart.plus(length);
	}
}
