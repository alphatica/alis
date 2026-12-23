package com.alphatica.alis.data.gpw.build;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpwQuoteRowTest {

	@Test
	void sessionWithVolumeIsTraded() {
		assertTrue(row(0.25, 100, 0).isTraded());
	}

	@Test
	void sessionWithTurnoverOnlyIsTraded() {
		assertTrue(row(0.25, 0, 0.05).isTraded());
	}

	@Test
	void sessionWithoutVolumeAndTurnoverIsNotTraded() {
		assertFalse(row(0.25, 0, 0).isTraded());
	}

	private static GpwQuoteRow row(double close, double volume, double turnover) {
		return new GpwQuoteRow(20180504, "PLLSTIA00018", "PLN", 0, 0, 0, close, 0, volume, turnover);
	}
}
