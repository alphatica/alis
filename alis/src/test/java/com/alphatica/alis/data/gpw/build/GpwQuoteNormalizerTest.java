package com.alphatica.alis.data.gpw.build;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GpwQuoteNormalizerTest {

	@Test
	void shouldRecoverMissingVolumeFromTurnover() {
		GpwQuoteRow filled = GpwQuoteNormalizer.fill(row(2.5, 0, 10));

		assertEquals(4000, filled.volume());
		assertEquals(2.5, filled.open());
	}

	@Test
	void shouldKeepPublishedVolume() {
		assertEquals(7, GpwQuoteNormalizer.fill(row(2.5, 7, 10)).volume());
	}

	@Test
	void shouldNotRecoverVolumeWithoutClose() {
		GpwQuoteRow filled = GpwQuoteNormalizer.fill(row(0, 0, 1_731_254.97));

		assertEquals(0, filled.volume());
		assertEquals(0, filled.close());
	}

	private static GpwQuoteRow row(double close, double volume, double turnover) {
		return new GpwQuoteRow(20060522, "PL99999999VD", "PLN", 0, 0, 0, close, 0, volume, turnover);
	}
}
