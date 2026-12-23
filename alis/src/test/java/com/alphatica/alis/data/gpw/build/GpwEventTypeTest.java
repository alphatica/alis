package com.alphatica.alis.data.gpw.build;


import com.alphatica.alis.data.gpw.download.GpwRawFiles;

import com.alphatica.alis.data.gpw.build.GpwEventType.Kind;
import com.alphatica.alis.data.gpw.build.GpwEventType.Source;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static com.alphatica.alis.data.gpw.build.GpwFundamentalsTest.series;
import static org.junit.jupiter.api.Assertions.assertEquals;

class GpwEventTypeTest {

	private static final String ISIN = "PLGSPR000014";

	@TempDir
	Path raw;

	@Test
	void shouldCallItDividendWhenSharesStayTheSame() throws IOException {
		assertEquals(new GpwEventType(Kind.DIVIDEND, Source.SHARES), type(0.2260, 100, 100.5));
	}

	@Test
	void shouldCallItSplitWhenSharesGrowByTheInverseOfFactor() throws IOException {
		assertEquals(new GpwEventType(Kind.SPLIT, Source.SHARES), type(0.2, 100, 500));
		assertEquals(new GpwEventType(Kind.REVERSE_SPLIT, Source.SHARES), type(100, 100, 1));
	}

	@Test
	void shouldCallItRightsOrOtherWhenSharesChangeOtherwise() throws IOException {
		assertEquals(new GpwEventType(Kind.RIGHTS_OR_OTHER, Source.SHARES), type(0.9, 100, 150));
	}

	@Test
	void shouldUseFactorWithoutShares() throws IOException {
		GpwFundamentals none = GpwFundamentals.read(raw, List.of(), new ArrayList<>());

		assertEquals(new GpwEventType(Kind.SPLIT, Source.FACTOR), GpwEventType.of(event(20180215, 0.2), none, List.of(event(20180215, 0.2))));
		assertEquals(new GpwEventType(Kind.DIVIDEND, Source.FACTOR), GpwEventType.of(event(20180215, 0.379), none,
				List.of(event(20180215, 0.379))));
		assertEquals(new GpwEventType(Kind.REVERSE_SPLIT, Source.FACTOR), GpwEventType.of(event(20180215, 10), none,
				List.of(event(20180215, 10))));
	}

	@Test
	void shouldUseFactorWhenTwoEventsFallBetweenTables() throws IOException {
		GpwFundamentals fundamentals = fundamentals(100, 500);
		List<GpwPriceEvent> events = List.of(event(20180210, 0.2), event(20180220, 0.9));

		assertEquals(new GpwEventType(Kind.SPLIT, Source.FACTOR), GpwEventType.of(events.getFirst(), fundamentals, events));
	}

	private GpwEventType type(double factor, double sharesBefore, double sharesAfter) throws IOException {
		GpwPriceEvent event = event(20180215, factor);
		return GpwEventType.of(event, fundamentals(sharesBefore, sharesAfter), List.of(event));
	}

	private GpwFundamentals fundamentals(double sharesBefore, double sharesAfter) throws IOException {
		Files.createDirectories(raw.resolve("kap"));
		Files.writeString(raw.resolve("kap/201801.csv"), GpwRawFiles.KAP_HEADER + "\n1;" + ISIN + ";GETIN;" + sharesBefore + ";100;25;1;50;10;2;---\n");
		Files.writeString(raw.resolve("kap/201802.csv"), GpwRawFiles.KAP_HEADER + "\n1;" + ISIN + ";GETIN;" + sharesAfter + ";100;25;1;50;10;2;---\n");
		return GpwFundamentals.read(raw, List.of(series(ISIN, "GETIN", 20180131, 1.0, 20180228, 1.0)), new ArrayList<>());
	}

	private static GpwPriceEvent event(int time, double factor) {
		return new GpwPriceEvent(time, ISIN, factor, 10, 10 * factor);
	}
}
