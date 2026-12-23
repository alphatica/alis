package com.alphatica.alis.data.gpw.load;

import com.alphatica.alis.data.StandardMarketData;
import com.alphatica.alis.data.market.Delisting;
import com.alphatica.alis.data.market.Market;
import com.alphatica.alis.data.market.MarketName;
import com.alphatica.alis.data.market.MarketType;
import com.alphatica.alis.data.time.Time;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static com.alphatica.alis.data.layer.Layer.CLOSE;
import static com.alphatica.alis.data.layer.Layer.HIGH;
import static com.alphatica.alis.data.layer.Layer.LOW;
import static com.alphatica.alis.data.layer.Layer.MV;
import static com.alphatica.alis.data.layer.Layer.OPEN;
import static com.alphatica.alis.data.layer.Layer.PB;
import static com.alphatica.alis.data.layer.Layer.PE;
import static com.alphatica.alis.data.layer.Layer.VOLUME;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpwLoaderTest {

	private static final String HEADER = "time,open,high,low,close,volume\n";
	private static final MarketName KGH = new MarketName("kgh");
	private static final MarketName ROB = new MarketName("rob");

	@TempDir
	Path gpw;

	@BeforeEach
	void writeQuotes() throws IOException {
		write("data/stocks/kgh.csv", HEADER + "20250102,10.0000,11.0000,9.5000,10.5000,1000\n"
				+ "20250103,10.5000,12.0000,10.4000,11.8000,2500\n");
		write("data/indices/wig20.csv", HEADER + "20250102,2000.0000,2010.0000,1990.0000,2005.0000,0\n"
				+ "20250103,2005.0000,2050.0000,2005.0000,2040.0000,0\n");
		write("data/stocks/rob.csv", HEADER + "20100104,20.0000,20.0000,20.0000,20.0000,100\n"
				+ "20100105,21.0000,21.0000,21.0000,21.0000,100\n"
				+ "20260702,4.0000,4.0000,4.0000,4.0000,100\n"
				+ "20260703,4.1000,4.1000,4.1000,4.1000,100\n");
		write("data/instruments.csv", GpwSegments.HEADER + "\n"
				+ "INDEX,wig20,1,PL9999999987,20250102,20250103,WIG20\n"
				+ "STOCK,kgh,1,PLKGHM000017,20250102,20250103,KGHM\n"
				+ "STOCK,rob,1,PLROBYG00016,20100104,20100108,ROBYG\n"
				+ "STOCK,rob,2,PLROBYG00321,20260702,20260703,ROBYG\n");
	}

	@Test
	void loadsMarketValueAndRatiosWithMissingValuesAsNaN() throws Exception {
		write("data/indicators/kgh.csv", "time,mv,pe,pb\n20250102,2100.00,,1.2000\n");
		write("data/indicators/rob.csv", "time,mv,pe,pb\n20100105,420.00,8.5000,0.9000\n20260703,82.00,9.0000,1.1000\n");

		StandardMarketData data = (StandardMarketData) GpwLoader.load(gpw).data();

		Market kgh = data.getMarket(KGH);
		assertEquals(2100f, kgh.getAtOrPrevious(new Time(20250102)).getData(MV, 0));
		assertTrue(Float.isNaN(kgh.getAtOrPrevious(new Time(20250102)).getData(PE, 0)));
		assertEquals(1.2f, kgh.getAtOrPrevious(new Time(20250102)).getData(PB, 0));
		assertTrue(Float.isNaN(kgh.getAtOrPrevious(new Time(20250103)).getData(MV, 0)));
		assertEquals(8.5f, data.getMarket(ROB, new Time(20100105)).getAtOrPrevious(new Time(20100105)).getData(PE, 0));
		assertEquals(82f, data.getMarket(ROB, new Time(20260703)).getAtOrPrevious(new Time(20260703)).getData(MV, 0));
		assertTrue(Float.isNaN(data.getMarket(new MarketName("wig20")).getAtOrPrevious(new Time(20250103)).getData(MV, 0)));
	}

	@Test
	void loadsStocksAndIndicesWithTypeFromDirectory() throws Exception {
		GpwLoadResult result = GpwLoader.load(gpw);

		assertEquals(4, result.data().listMarkets(market -> true).size());
		assertEquals(MarketType.STOCK, result.data().getMarket(KGH).getType());
		assertEquals(MarketType.INDEX, result.data().getMarket(new MarketName("wig20")).getType());
		assertEquals(List.of(), result.problems());
	}

	@Test
	void readsPricesAndVolume() throws Exception {
		Market market = GpwLoader.load(gpw).data().getMarket(KGH);

		var quote = market.getAt(new Time(20250103));
		assertEquals(10.5f, quote.getData(OPEN, 0));
		assertEquals(12.0f, quote.getData(HIGH, 0));
		assertEquals(10.4f, quote.getData(LOW, 0));
		assertEquals(11.8f, quote.getData(CLOSE, 0));
		assertEquals(2500f, quote.getData(VOLUME, 0));
		assertEquals(2, market.getTimes().size());
	}

	@Test
	void splitsFileIntoSegmentsFromInstruments() throws Exception {
		StandardMarketData data = GpwLoader.load(gpw).data();

		List<Market> segments = data.listMarkets(market -> market.getName().equals(ROB));
		assertEquals(2, segments.size());
		Market old = data.getMarket(ROB, new Time(20100105));
		assertEquals(List.of(new Time(20100104), new Time(20100105)), old.getTimes());
		assertEquals(List.of(new Time(20260702), new Time(20260703)), data.getMarket(ROB).getTimes());
		assertNull(data.getMarket(ROB, new Time(20200102)));
		assertNull(old.getAtOrNext(new Time(20100106)));
		assertSame(data.getMarket(ROB), data.getMarket(ROB, new Time(20260703)));
	}

	@Test
	void acceptsDataDirectoryItselfAndReadsDelistingsFromItsParent() throws Exception {
		write("delisted.csv", "date,ticker,price\n20100111,rob,19.5\n");

		GpwLoadResult result = GpwLoader.load(gpw.resolve("data"));

		assertEquals(4, result.data().listMarkets(market -> true).size());
		assertEquals(List.of(new Delisting(ROB, new Time(20100111), 19.5)), result.data().getDelistings());
	}

	@Test
	void keepsDelistingAfterSegmentEnd() throws Exception {
		write("delisted.csv", "date,ticker,price\n20100111,rob,19.5\n");

		GpwLoadResult result = GpwLoader.load(gpw);

		assertEquals(List.of(new Delisting(ROB, new Time(20100111), 19.5)), result.data().getDelistings());
		assertEquals(List.of(), result.problems());
	}

	@Test
	void skipsDelistingThatContradictsData() throws Exception {
		write("delisted.csv", "date,ticker,price\n20100108,rob,19.5\n20260703,rob,4.0\n20250103,kgh,0\n");

		GpwLoadResult result = GpwLoader.load(gpw);

		assertTrue(result.data().getDelistings().isEmpty());
		assertEquals(List.of(
				"delisted.csv: rob 20100108: contradicts data, quoted 20100104..20100108, skipped",
				"delisted.csv: rob 20260703: contradicts data, quoted 20260702..20260703, skipped",
				"delisted.csv: kgh 20250103: contradicts data, quoted 20250102..20250103, skipped"), descriptions(result));
		assertEquals(List.of(
				"In " + delisted() + " change the date in the line for rob from 20100108 to 20250102: rob is quoted until 20100108.",
				"Remove the line for 20260703 of rob from " + delisted() + ": rob is still quoted, last session 20260703.",
				"In " + delisted() + " change the date in the line for kgh from 20250103 to 20260702: kgh is quoted until 20250103."),
				helps(result));
		assertTrue(result.problems().stream().allMatch(problem -> problem.kind() == GpwEvent.Kind.DELISTING_PROBLEM));
		assertEquals(List.of("rob", "rob", "kgh"), result.problems().stream().map(GpwEvent::ticker).toList());
	}

	@Test
	void suggestsCompanyLastQuotedBeforeDelistingDate() throws Exception {
		write("data/stocks/abc.csv", HEADER + "20100104,3.0000,3.0000,3.0000,3.0000,100\n20100105,3.0000,3.0000,3.0000,3.0000,100\n");
		Files.writeString(gpw.resolve("data/instruments.csv"), "STOCK,abc,1,PLABC0000001,20100104,20100105,ABC\n",
				java.nio.file.StandardOpenOption.APPEND);
		write("delisted.csv", "date,ticker,price\n20250102,kgh,0\n");

		GpwLoadResult result = GpwLoader.load(gpw);

		assertEquals(List.of("In " + delisted() + " change kgh to abc in the line for 20250102 (last quoted on 20100105): kgh is quoted "
				+ "until 20250103."), helps(result));
	}

	@Test
	void skipsDelistingOfUnknownMarketOrBeforeFirstSession() throws Exception {
		write("delisted.csv", "date,ticker,price\n20250110,xyz,1.0\n20090105,rob,1.0\n");

		GpwLoadResult result = GpwLoader.load(gpw);

		assertTrue(result.data().getDelistings().isEmpty());
		assertEquals(List.of(
				"delisted.csv: xyz 20250110: unknown market, skipped",
				"delisted.csv: rob 20090105: before the first session, skipped"), descriptions(result));
		assertEquals(List.of(
				"In " + delisted() + " change xyz to kgh in the line for 20250110 (last quoted on 20250103): xyz is not a GPW market.",
				"Remove the line for 20090105 of rob from " + delisted() + ": rob is first quoted on 20100104, so the line closes nothing."),
				helps(result));
	}

	@Test
	void reportsBrokenDelistingLines() throws Exception {
		write("delisted.csv", "date,ticker,price\n20250110,kgh,\n20250113,kgh,25.0\n");

		GpwLoadResult result = GpwLoader.load(gpw);

		assertEquals(List.of(new Delisting(KGH, new Time(20250113), 25.0)), result.data().getDelistings());
		assertEquals(List.of("delisted.csv line 2: missing price: 20250110,kgh,"), descriptions(result));
		assertEquals(List.of("Fix line 2 in " + delisted() + ": each line is date,ticker,price - the first session without quotes "
				+ "(YYYYMMDD), the market name and the price per share (buyout price, or 0 after bankruptcy)."), helps(result));
	}

	@Test
	void loadsEveryFileAsOneSegmentWithoutInstruments() throws Exception {
		Files.delete(gpw.resolve("data/instruments.csv"));

		GpwLoadResult result = GpwLoader.load(gpw);

		assertEquals(1, result.data().listMarkets(market -> market.getName().equals(ROB)).size());
		assertEquals(List.of("instruments.csv not found, every file is loaded as one segment"), descriptions(result));
		assertEquals(List.of("Nothing to change: the next Update & Load with a new session rebuilds instruments.csv."), helps(result));
	}

	@Test
	void usesQuotedSessionsForDelistingsWithoutInstruments() throws Exception {
		Files.delete(gpw.resolve("data/instruments.csv"));
		write("delisted.csv", "date,ticker,price\n20250103,kgh,0\n");

		GpwLoadResult result = GpwLoader.load(gpw);

		assertTrue(result.data().getDelistings().isEmpty());
		assertEquals("delisted.csv: kgh 20250103: contradicts data, quoted 20250102..20250103, skipped",
				result.problems().getLast().description());
	}

	@Test
	void reportsBrokenInstrumentLinesAndLoadsTheRest() throws Exception {
		write("data/instruments.csv", GpwSegments.HEADER + "\nSTOCK,rob,x,PLROBYG00016,20100104,20100108,ROBYG\n"
				+ "STOCK,rob,2,PLROBYG00321,20260702,20260703,ROBYG\n");

		GpwLoadResult result = GpwLoader.load(gpw);

		assertEquals(1, result.data().listMarkets(market -> market.getName().equals(ROB)).size());
		assertEquals(1, result.problems().size());
		assertTrue(result.problems().getFirst().description().startsWith("instruments.csv line 2: "), result.problems().getFirst().description());
	}

	private static List<String> descriptions(GpwLoadResult result) {
		return result.problems().stream().map(GpwEvent::description).toList();
	}

	private static List<String> helps(GpwLoadResult result) {
		return result.problems().stream().map(GpwEvent::help).toList();
	}

	private Path delisted() {
		return gpw.toAbsolutePath().normalize().resolve("delisted.csv");
	}

	private void write(String path, String content) throws IOException {
		Path file = gpw.resolve(path);
		Files.createDirectories(file.getParent());
		Files.writeString(file, content);
	}
}
