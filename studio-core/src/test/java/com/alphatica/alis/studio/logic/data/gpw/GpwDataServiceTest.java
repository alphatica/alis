package com.alphatica.alis.studio.logic.data.gpw;

import com.alphatica.alis.data.gpw.build.GpwDataBuilder;
import com.alphatica.alis.data.gpw.download.GpwRawFiles;
import com.alphatica.alis.data.gpw.download.GpwStatus;
import com.alphatica.alis.data.market.MarketName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpwDataServiceTest {

	@TempDir
	Path gpw;

	private final ByteArrayOutputStream output = new ByteArrayOutputStream();
	private final PrintStream out = new PrintStream(output, true, StandardCharsets.UTF_8);

	@Test
	void shouldAskForConfirmationOfFullOrNewConnectDownload() {
		GpwStatus none = new GpwStatus(GpwStatus.State.NONE, null, 0, null, 1040, 100, true);
		GpwStatus ready = new GpwStatus(GpwStatus.State.READY, 20261209, 3, null, null, 100, false);
		GpwStatus withoutNewConnect = new GpwStatus(GpwStatus.State.READY, 20261209, 3, null, null, 100, true);

		assertEquals(Optional.of(GpwDataService.FULL_DOWNLOAD_NOT_CONFIRMED), GpwDataService.notConfirmed(none, false));
		assertEquals(Optional.empty(), GpwDataService.notConfirmed(ready, false));
		assertEquals(Optional.of(GpwDataService.NEWCONNECT_DOWNLOAD_NOT_CONFIRMED), GpwDataService.notConfirmed(withoutNewConnect, false));
		assertEquals(Optional.empty(), GpwDataService.notConfirmed(withoutNewConnect, true));
		assertEquals(Optional.empty(), GpwDataService.notConfirmed(none, true));
	}

	@Test
	void shouldBuildFromRawWithoutWritingIntoTheDirectory() throws IOException {
		writeRaw(10);
		Files.writeString(gpw.resolve("tickers.csv"), "isin,ticker\nPLPKO0000016,PKO\n");
		List<Path> before = files();

		GpwDataService.Loaded loaded = GpwDataService.loadDirectory(gpw, out);

		assertNotNull(loaded.result().data().getMarket(new MarketName("pko")));
		assertEquals(before, files());
		assertTrue(log().contains("Building data from"), log());
	}

	@Test
	void shouldLoadPreparedData() throws IOException {
		writeRaw(10);
		GpwDataBuilder.build(gpw, out, LocalDate.of(2026, 12, 14));
		Files.delete(gpw.resolve("raw/stocks/PKOBP.csv"));
		Files.delete(gpw.resolve("raw/stocks"));
		Files.delete(gpw.resolve("raw"));

		GpwDataService.Loaded loaded = GpwDataService.loadDirectory(gpw, out);

		assertNotNull(loaded.result().data().getMarket(new MarketName("pkobp")));
		assertTrue(log().contains("Loading prepared data from"), log());
	}

	@Test
	void shouldPreferPreparedDataWhenItMatchesState() throws IOException {
		writeRaw(10);
		GpwDataBuilder.build(gpw, out, LocalDate.of(2026, 12, 14));
		Files.writeString(gpw.resolve("state.csv"), "last_session\n20100113\n");

		GpwDataService.loadDirectory(gpw, out);

		assertTrue(log().contains("Loading prepared data from"), log());
	}

	@Test
	void shouldBuildFromRawWhenPreparedDataIsOlder() throws IOException {
		writeRaw(10);
		GpwDataBuilder.build(gpw, out, LocalDate.of(2026, 12, 14));
		Files.writeString(gpw.resolve("state.csv"), "last_session\n20100120\n");

		GpwDataService.loadDirectory(gpw, out);

		assertTrue(log().contains("Building data from"), log());
	}

	@Test
	void shouldAcceptRawAndDataDirectoriesThemselves() throws IOException {
		writeRaw(10);
		GpwDataBuilder.build(gpw, out, LocalDate.of(2026, 12, 14));

		assertNotNull(GpwDataService.loadDirectory(gpw.resolve("raw"), out).result().data().getMarket(new MarketName("pkobp")));
		assertNotNull(GpwDataService.loadDirectory(gpw.resolve("data"), out).result().data().getMarket(new MarketName("pkobp")));
	}

	@Test
	void shouldRejectUnknownDirectory() throws IOException {
		Files.createDirectories(gpw.resolve("data/stocks"));
		Files.writeString(gpw.resolve("data/stocks/abc.txt"), "<TICKER>,<PER>,<DATE>\n");

		IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () -> GpwDataService.loadDirectory(gpw, out));

		assertTrue(exception.getMessage().startsWith("Not GPW data"), exception.getMessage());
	}

	@Test
	void shouldRefuseFullDownloadWithoutConfirmation() {
		IllegalStateException exception = assertThrows(IllegalStateException.class,
				() -> GpwDataService.download(gpw, false, (stage, done, total, secondsLeft) -> {
				}, () -> false, out));

		assertEquals("Full download needs confirmation", exception.getMessage());
		assertFalse(Files.exists(gpw.resolve("state.csv")));
	}

	private void writeRaw(int sessions) throws IOException {
		List<List<String>> rows = new ArrayList<>();
		for (int day = 0; day < sessions; day++) {
			rows.add(List.of(String.format("%02d-01-2010", 4 + day), "PLPKO0000016", "PLN", "10,0000", "10,0000", "10,0000", "10,0000",
					"0,00", "100", "1", "1,00"));
		}
		GpwRawFiles.write(gpw.resolve("raw/stocks"), "PKOBP", rows);
	}

	private List<Path> files() throws IOException {
		try (Stream<Path> paths = Files.walk(gpw)) {
			return paths.sorted().toList();
		}
	}

	private String log() {
		return output.toString(StandardCharsets.UTF_8);
	}
}
