package com.alphatica.alis.data.gpw.build;

import com.alphatica.alis.data.gpw.download.GpwInstrumentName;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GpwSymbolTest {

	@Test
	void lowerCasesPlainSymbol() {
		assertEquals("kghm", GpwSymbol.fileName(new GpwInstrumentName("KGHM")));
	}

	@Test
	void replacesSpaceWithUnderscore() {
		assertEquals("big_2", GpwSymbol.fileName(new GpwInstrumentName("BIG%202")));
	}

	@Test
	void repairsBrokenEncodingAndStripsDiacritics() {
		assertEquals("gorazdze", GpwSymbol.fileName(new GpwInstrumentName("G%C3%93RA%C2%AFD%C2%AFE")));
		assertEquals("jaroslaw", GpwSymbol.fileName(new GpwInstrumentName("JAROS%C2%A3AW")));
	}

	@Test
	void keepsCorrectPolishLetters() {
		assertEquals("zywiec", GpwSymbol.fileName(new GpwInstrumentName("%C5%BBYWIEC")));
		assertEquals("lodz_kolo", GpwSymbol.fileName(new GpwInstrumentName("%C5%81%C3%93D%C5%B9%20KO%C5%81O")));
		assertEquals("wigtechtr", GpwSymbol.fileName(new GpwInstrumentName("WIGTECHTR%C2%A0")));
	}

	@Test
	void makesTickerSafeForFileAndMarketName() {
		assertEquals("pko", GpwSymbol.safe("PKO"));
		assertEquals("a_b", GpwSymbol.safe("A.B"));
		assertEquals("zab_1", GpwSymbol.safe("/ŻAB\\ 1."));
		assertEquals("", GpwSymbol.safe("."));
	}
}
