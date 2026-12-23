package com.alphatica.alis.data.gpw.download;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpwInstrumentNameTest {

	@Test
	void keepsPlainNameReadable() {
		GpwInstrumentName name = GpwInstrumentName.ofBytes("KGHM".getBytes(StandardCharsets.ISO_8859_1));
		assertEquals("KGHM", name.encoded());
		assertEquals("KGHM", name.display());
	}

	@Test
	void encodesSpaces() {
		GpwInstrumentName name = GpwInstrumentName.ofBytes("BIG 2".getBytes(StandardCharsets.ISO_8859_1));
		assertEquals("BIG%202", name.encoded());
		assertEquals("BIG 2", name.display());
	}

	@Test
	void keepsBrokenBytesUnchanged() {
		// GPW serves 'GORAZDZE' as cp1250 bytes wrapped into UTF-8; they must survive a round trip,
		// because sending different bytes returns a different set of quotes.
		byte[] raw = {'G', (byte) 0xC3, (byte) 0x93, 'R', 'A', (byte) 0xC2, (byte) 0xAF, 'D', (byte) 0xC2, (byte) 0xAF, 'E'};
		GpwInstrumentName name = GpwInstrumentName.ofBytes(raw);
		assertEquals("G%C3%93RA%C2%AFD%C2%AFE", name.encoded());
		assertArrayEquals(raw, name.toBytes());
	}

	@Test
	void trimsSpacesAndNonBreakingSpacesAtBothEnds() {
		assertEquals("WIGTECHTR", new GpwInstrumentName("WIGTECHTR%C2%A0").trimmed().encoded());
		assertEquals("BIG%202", new GpwInstrumentName("%20%C2%A0BIG%202%20%C2%A0").trimmed().encoded());
		assertEquals("", new GpwInstrumentName("%C2%A0").trimmed().encoded());
		assertEquals("G%C3%93RA%C2%AFD%C2%AFE", new GpwInstrumentName("G%C3%93RA%C2%AFD%C2%AFE").trimmed().encoded());
	}

	@Test
	void treatsNamesDifferingInCaseOrEdgeSpacesAsSame() {
		assertTrue(GpwInstrumentName.isSameName("mWIG40dvp", "MWIG40DVP"));
		assertTrue(GpwInstrumentName.isSameName("WIGTECHTR%C2%A0", "WIGTECHTR"));
		assertTrue(GpwInstrumentName.isSameName("%C5%BByWIEC", "%C5%BBYWIEC"));
		assertTrue(GpwInstrumentName.isSameName("%C5%BCywiec", "%C5%BBYWIEC"));
		assertFalse(GpwInstrumentName.isSameName("BIG%202", "BIG2"));
		assertFalse(GpwInstrumentName.isSameName("GORA%A3D%A3E", "GORA%AFD%AFE"));
		assertFalse(GpwInstrumentName.isSameName("WIG20", null));
	}

	@Test
	void restoresBytesFromEncodedForm() {
		GpwInstrumentName name = new GpwInstrumentName("JAROS%C2%A3AW");
		assertArrayEquals(new byte[]{'J', 'A', 'R', 'O', 'S', (byte) 0xC2, (byte) 0xA3, 'A', 'W'}, name.toBytes());
	}
}
