package com.alphatica.alis.data.gpw.build;

import java.util.List;

/**
 * What the price adjustment did for one instrument.
 *
 * @param applied  adjustments taken from a reliable reported change
 * @param ignored  mismatches left alone because the reported change is not trustworthy there
 * @param events   applied adjustments, oldest first
 */
record GpwAdjustmentReport(int applied, int ignored, List<GpwPriceEvent> events, List<Pending> pending) {

	public record Pending(int time, String isin, double factor, int sessions) {
	}
}
