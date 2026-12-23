package com.alphatica.alis.data.gpw.download;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import static com.alphatica.alis.data.gpw.download.GpwTickerList.Change.ADDED;
import static com.alphatica.alis.data.gpw.download.GpwTickerList.Change.CHANGED;
import static com.alphatica.alis.data.gpw.download.GpwTickerList.Change.UNCHANGED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpwTickerListTest {

	@TempDir
	Path directory;

	@Test
	void shouldStartEmptyWithoutFile() throws IOException {
		GpwTickerList list = GpwTickerList.load(file());

		assertTrue(list.entries().isEmpty());
		assertFalse(Files.exists(file()));
	}

	@Test
	void shouldAddEntriesSortedByTicker() throws IOException {
		GpwTickerList list = GpwTickerList.load(file());

		assertEquals(ADDED, list.update("PLPKO0000016", "PKO"));
		assertEquals(ADDED, list.update("PLCD00000016", "CDR"));
		assertEquals(ADDED, list.update("PLKGHM000017", "KGH"));

		assertEquals("isin,ticker\nPLCD00000016,CDR\nPLKGHM000017,KGH\nPLPKO0000016,PKO\n", read());
		assertEquals(Optional.of("KGH"), GpwTickerList.load(file()).ticker("PLKGHM000017"));
	}

	@Test
	void shouldKeepPreviousEntriesWhenWriteFails() throws IOException {
		GpwTickerList list = GpwTickerList.load(directory.resolve("missing").resolve(GpwTickerList.FILE));

		assertThrows(IOException.class, () -> list.update("PLPKO0000016", "PKO"));

		assertEquals(Optional.empty(), list.ticker("PLPKO0000016"));
		assertTrue(list.entries().isEmpty());
	}

	@Test
	void shouldChangeTickerOfKnownIsin() throws IOException {
		GpwTickerList.load(file()).update("PLCPMDA00011", "CPA");

		GpwTickerList list = GpwTickerList.load(file());
		assertEquals(CHANGED, list.update("PLCPMDA00011", "BDF"));

		assertEquals("isin,ticker\nPLCPMDA00011,BDF\n", read());
	}

	@Test
	void shouldNotRewriteFileForSameTicker() throws IOException {
		GpwTickerList.load(file()).update("PLPKO0000016", "PKO");
		Files.writeString(file(), "isin,ticker\nPLPKO0000016,PKO\n");

		assertEquals(UNCHANGED, GpwTickerList.load(file()).update("PLPKO0000016", "PKO"));
		assertEquals("isin,ticker\nPLPKO0000016,PKO\n", read());
	}

	@Test
	void shouldKeepEntriesThatAreNotUpdated() throws IOException {
		Files.writeString(file(), "isin,ticker\nPLHOLWD00017,HLD\nPLPKO0000016,PKO\n");

		GpwTickerList list = GpwTickerList.load(file());
		list.update("PLKGHM000017", "KGH");

		assertEquals(Map.of("PLHOLWD00017", "HLD", "PLPKO0000016", "PKO", "PLKGHM000017", "KGH"), list.entries());
		assertEquals("isin,ticker\nPLHOLWD00017,HLD\nPLKGHM000017,KGH\nPLPKO0000016,PKO\n", read());
	}

	@Test
	void shouldSortSameTickerByIsin() throws IOException {
		GpwTickerList list = GpwTickerList.load(file());
		list.update("PLROBYG00321", "ROB");
		list.update("PLROBYG00016", "ROB");

		assertEquals("isin,ticker\nPLROBYG00016,ROB\nPLROBYG00321,ROB\n", read());
	}

	@Test
	void shouldRejectBrokenFile() throws IOException {
		Files.writeString(file(), "isin;ticker\n");
		assertThrows(IOException.class, () -> GpwTickerList.load(file()));

		Files.writeString(file(), "isin,ticker\nPLPKO0000016\n");
		assertThrows(IOException.class, () -> GpwTickerList.load(file()));

		Files.writeString(file(), "isin,ticker\nPLPKO0000016,PKO\nPLPKO0000016,PKN\n");
		assertThrows(IOException.class, () -> GpwTickerList.load(file()));
	}

	private Path file() {
		return directory.resolve("tickers.csv");
	}

	private String read() throws IOException {
		return Files.readString(file(), StandardCharsets.UTF_8);
	}
}
