package com.alphatica.alis.data.gpw.build;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GpwCsvWriterTest {

	@Test
	void shouldWriteVolumeWithSixSignificantDigits() {
		assertEquals("729.295", GpwCsvWriter.volume(729.2954));
		assertEquals("68.5655", GpwCsvWriter.volume(68.56553));
		assertEquals("0.00518135", GpwCsvWriter.volume(1.0 / 193));
		assertEquals("102.041", GpwCsvWriter.volume(100 / 0.98));
	}

	@Test
	void shouldWritePriceWithFourDecimalsAndAtLeastFourSignificantDigits() {
		assertEquals("12345.6789", GpwCsvWriter.price(12_345.67891));
		assertEquals("0.1235", GpwCsvWriter.price(0.12345));
		assertEquals("0.1000", GpwCsvWriter.price(0.1));
		assertEquals("0.0000", GpwCsvWriter.price(0));
		assertEquals("0.01235", GpwCsvWriter.price(0.012345));
		assertEquals("0.001230", GpwCsvWriter.price(0.00123));
		assertEquals("0.00004568", GpwCsvWriter.price(0.000045678));
		assertEquals("0.1000", GpwCsvWriter.price(0.099996));
	}

	@Test
	void shouldWriteWholeVolumeWithoutFraction() {
		assertEquals("0", GpwCsvWriter.volume(0));
		assertEquals("100", GpwCsvWriter.volume(100));
		assertEquals("100000", GpwCsvWriter.volume(99_999.96));
		assertEquals("1258048", GpwCsvWriter.volume(1_258_047.959));
		assertEquals("2312679", GpwCsvWriter.volume(2_312_679));
		assertEquals("0", GpwCsvWriter.volume(Double.NaN));
	}
}
