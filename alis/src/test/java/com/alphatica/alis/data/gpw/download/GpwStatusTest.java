package com.alphatica.alis.data.gpw.download;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GpwStatusTest {

	private static final LocalDate TODAY = LocalDate.of(2026, 12, 14);
	private static final int NEWCONNECT_DAYS = GpwUpdater.weekdays(LocalDate.of(2007, 8, 30), TODAY).size();
	private static final long WHOLE_DOWNLOAD = Math.round(955 * 31.5 + 85 * 10 + 400 * 3.7 + (263 * 3.5 + NEWCONNECT_DAYS * 3.8));

	@TempDir
	Path gpw;

	@Test
	void shouldCountMissingWeekdaysSinceLastSession() throws IOException {
		GpwFullDownload.writeState(gpw.resolve("state.csv"), 20261209);
		Files.createDirectories(GpwNewConnectRaw.directory(gpw));

		assertEquals(new GpwStatus(GpwStatus.State.READY, 20261209, 3, null, null, Math.round(3 * 9 + 263 * 3.5 + (3 * 3.8 + 0)), false),
				GpwStatus.read(gpw, TODAY));
	}

	@Test
	void shouldAddNewConnectHistoryWhenMissing() throws IOException {
		GpwFullDownload.writeState(gpw.resolve("state.csv"), 20261209);
		int historyDays = GpwUpdater.weekdays(LocalDate.of(2007, 8, 30), LocalDate.of(2026, 12, 9)).size();

		assertEquals(new GpwStatus(GpwStatus.State.READY, 20261209, 3, null, null,
				Math.round(3 * 9 + 263 * 3.5 + (3 * 3.8 + historyDays * 3.8)), true), GpwStatus.read(gpw, TODAY));
	}

	@Test
	void shouldCountOnlyMonthsMissingInRaw() throws IOException {
		GpwFullDownload.writeState(gpw.resolve("state.csv"), 20261211);
		Files.createDirectories(GpwNewConnectRaw.directory(gpw));
		Files.createDirectories(gpw.resolve("raw/kap"));
		for (int month = 1; month <= 11; month++) {
			Files.writeString(gpw.resolve("raw/kap/2026%02d.csv".formatted(month)), "");
		}

		assertEquals(Math.round(9 + 252 * 3.5 + 3.8), GpwStatus.read(gpw, TODAY).estimatedSeconds());
	}

	@Test
	void shouldEstimateWholeDownloadWithoutData() throws IOException {
		assertEquals(new GpwStatus(GpwStatus.State.NONE, null, 0, null, 1040, WHOLE_DOWNLOAD, true),
				GpwStatus.read(gpw, TODAY));
	}

	@Test
	void shouldCountPagesLeftInInterruptedDownload() throws IOException {
		GpwPageCache cache = new GpwPageCache(gpw.resolve("cache_full_20261213"));
		cache.write(GpwPageCache.instrumentListKey(GpwInstrumentType.STOCK), "KGHM\nPKOBP\nCDPROJEKT\n".getBytes(StandardCharsets.US_ASCII));
		cache.write(GpwPageCache.instrumentListKey(GpwInstrumentType.INDEX), "WIG20\n".getBytes(StandardCharsets.US_ASCII));
		cache.write(GpwPageCache.instrumentKey(GpwInstrumentType.STOCK, new GpwInstrumentName("KGHM")), new byte[1]);
		cache.write(GpwNewConnectDownload.key(LocalDate.of(2007, 8, 30)), new byte[1]);
		cache.write(GpwNewConnectDownload.key(LocalDate.of(2007, 8, 31)), new byte[1]);

		assertEquals(new GpwStatus(GpwStatus.State.INTERRUPTED, null, 0, 3, 4,
						Math.round(2 * 31.5 + 10 + 400 * 3.7 + (263 * 3.5 + (NEWCONNECT_DAYS - 2) * 3.8)), true),
				GpwStatus.read(gpw, TODAY));
	}

	@Test
	void shouldEstimateWholeDownloadWhenListsAreNotCachedYet() throws IOException {
		new GpwPageCache(gpw.resolve("cache_full_20261213")).write(
				GpwPageCache.instrumentKey(GpwInstrumentType.STOCK, new GpwInstrumentName("KGHM")), new byte[1]);

		GpwStatus status = GpwStatus.read(gpw, TODAY);

		assertEquals(List.of(GpwStatus.State.INTERRUPTED, WHOLE_DOWNLOAD), List.of(status.state(), status.estimatedSeconds()));
		assertEquals(null, status.pagesLeft());
		assertEquals(1040, status.instruments());
	}
}
