package com.alphatica.alis.data.gpw.download;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpwNewConnectRawTest {

	@TempDir
	Path gpw;

	@Test
	void shouldAppendQuotesByNameAndWriteIndicatorsPerDay() throws IOException {
		Path newConnect = GpwNewConnectRaw.directory(gpw);
		TreeMap<LocalDate, GpwNewConnectDay.Day> days = new TreeMap<>();
		days.put(LocalDate.of(2020, 4, 14), day("14-04-2020", "385,0000"));
		days.put(LocalDate.of(2020, 4, 15), day("15-04-2020", "390,0000"));

		assertEquals(2, GpwNewConnectRaw.write(newConnect, days));
		assertEquals(0, GpwNewConnectRaw.write(newConnect, days));

		assertEquals(GpwRawFiles.HEADER + "\n"
				+ "CREEPYJAR;14-04-2020;PLCRPJR00019;PLN;1,0000;1,0000;1,0000;385,0000;0,00;1;1;0,39\n"
				+ "CREEPYJAR;15-04-2020;PLCRPJR00019;PLN;1,0000;1,0000;1,0000;390,0000;0,00;1;1;0,39\n",
				Files.readString(newConnect.resolve("stocks/CREEPYJAR.csv")));
		assertEquals(GpwNewConnectDay.INDICATORS_HEADER + "\n1;PLCRPJR00019;CREEPYJAR;650;679 436;261,58;7,46;2019-12-31;J;35,06;x;---\n",
				Files.readString(newConnect.resolve("indicators/20200415.csv")));
		assertTrue(Files.exists(newConnect.resolve("indicators/20200414.csv")));
	}

	@Test
	void shouldRejectSeparatorInIndicators() {
		TreeMap<LocalDate, GpwNewConnectDay.Day> days = new TreeMap<>();
		days.put(LocalDate.of(2020, 4, 14), new GpwNewConnectDay.Day(List.of(), List.of(List.of("1", "A;B"))));
		assertThrows(IOException.class, () -> GpwNewConnectRaw.write(gpw, days));
	}

	@Test
	void shouldMergeMissingSessions() throws IOException {
		assertEquals(List.of(), GpwNewConnectRaw.missing(gpw));
		GpwNewConnectRaw.addMissing(gpw, List.of());
		assertEquals("date\n", Files.readString(gpw.resolve("missing.csv")));
		GpwNewConnectRaw.addMissing(gpw, List.of(20100105, 20080102));
		GpwNewConnectRaw.addMissing(gpw, List.of(20090105, 20100105));
		assertEquals(List.of(20080102, 20090105, 20100105), GpwNewConnectRaw.missing(gpw));
		assertEquals("date\n20080102\n20090105\n20100105\n", Files.readString(gpw.resolve("missing.csv")));
	}

	@Test
	void shouldPublishTemporaryDirectory() throws IOException {
		Files.createDirectories(GpwNewConnectRaw.directory(gpw).resolve("stocks"));
		Files.writeString(GpwNewConnectRaw.directory(gpw).resolve("stocks/OLD.csv"), "old");
		Files.createDirectories(GpwNewConnectRaw.tempDirectory(gpw).resolve("stocks"));
		Files.writeString(GpwNewConnectRaw.tempDirectory(gpw).resolve("stocks/NEW.csv"), "new");

		GpwNewConnectRaw.publish(gpw);

		assertTrue(GpwNewConnectRaw.exists(gpw));
		assertFalse(Files.exists(GpwNewConnectRaw.directory(gpw).resolve("stocks/OLD.csv")));
		assertEquals("new", Files.readString(GpwNewConnectRaw.directory(gpw).resolve("stocks/NEW.csv")));
		assertFalse(Files.exists(GpwNewConnectRaw.tempDirectory(gpw)));
	}

	private static GpwNewConnectDay.Day day(String date, String close) {
		return new GpwNewConnectDay.Day(
				List.of(new GpwXlsDay.Line("CREEPYJAR", List.of(date, "PLCRPJR00019", "PLN", "1,0000", "1,0000", "1,0000", close, "0,00",
						"1", "1", "0,39"))),
				List.of(List.of("1", "PLCRPJR00019", "CREEPYJAR", "650", "679 436", "261,58", "7,46", "2019-12-31", "J", "35,06", "x",
						"---")));
	}
}
