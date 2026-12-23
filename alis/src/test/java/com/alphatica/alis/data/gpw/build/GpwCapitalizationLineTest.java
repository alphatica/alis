package com.alphatica.alis.data.gpw.build;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GpwCapitalizationLineTest {

	@Test
	void shouldReadPolishNumber() {
		assertEquals(1234.5, GpwCapitalizationLine.value(" 1 234,5 "));
		assertEquals(13_921_975, GpwCapitalizationLine.value("13\u00a0921\u00a0975"));
	}

	@Test
	void shouldTreatMarkersOfMissingValueAsNaN() {
		assertEquals(Double.NaN, GpwCapitalizationLine.value(""));
		assertEquals(Double.NaN, GpwCapitalizationLine.value("x"));
		assertEquals(Double.NaN, GpwCapitalizationLine.value("---"));
		assertEquals(Double.NaN, GpwCapitalizationLine.value("n.d."));
	}

	@Test
	void shouldRejectOtherText() {
		assertThrows(NumberFormatException.class, () -> GpwCapitalizationLine.value("b.d."));
	}
}
