package com.alphatica.alis.data.gpw.build;

import com.alphatica.alis.data.gpw.download.GpwRawFiles;
import com.alphatica.alis.data.gpw.download.GpwRawRow;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpwFundamentalsTest {

	@TempDir
	Path raw;

	private final List<String> messages = new ArrayList<>();

	@Test
	void shouldReadNumbersWrittenBothWays() {
		assertEquals(1000.0, GpwCapitalizationLine.value("1 000,00"));
		assertEquals(26500.0, GpwCapitalizationLine.value("26 500"));
		assertEquals(1160.942049, GpwCapitalizationLine.value("1160.942049"));
		assertEquals(-34.48, GpwCapitalizationLine.value("-34.48"));
		assertTrue(Double.isNaN(GpwCapitalizationLine.value("x")));
		assertTrue(Double.isNaN(GpwCapitalizationLine.value("---")));
		assertTrue(Double.isNaN(GpwCapitalizationLine.value("--")));
	}

	@Test
	void shouldUseIsinFromTheTableAndLastSessionOfTheMonthAsDate() throws IOException {
		kap("201801", "1;PLPKO0000016;PKOBP;1250;57075;13756.99;8.22;35352;19.8;1.61;---");

		GpwFundamentals fundamentals = read(series("PLPKO0000016", "PKOBP", 20180130, 45.66, 20180131, 45.66));

		assertEquals(new GpwFundamental(20180131, 1250, 57075, 19.8, 1.61), fundamentals.at("PLPKO0000016", 20180205).orElseThrow());
		assertTrue(fundamentals.at("PLPKO0000016", 20180130).isEmpty());
	}

	@Test
	void shouldFindIsinByNameWhenCapitalisationFitsThePrice() throws IOException {
		kap("200501", "1;;PKOBP;1 000,00;26 500;6 543;12,76;7 665,45;18,3;3,46;---");

		GpwFundamentals fundamentals = read(series("PLPKO0000016", "PKOBP", 20050131, 26.5));

		assertEquals(26500, fundamentals.at("PLPKO0000016", 20050131).orElseThrow().marketValue());
	}

	@Test
	void shouldFindIsinByUniquePriceWhenNameIsOld() throws IOException {
		kap("200501", "1;;TPSA;1 368,77;28 251;8 423;7,45;18 457,00;11,60;1,53;7,3");

		GpwFundamentals fundamentals = read(series("PLTLKPL00017", "ORANGEPL", 20050131, 20.64),
				series("PLOTHER00001", "OTHER", 20050131, 3.0));

		assertEquals(1368.77, fundamentals.at("PLTLKPL00017", 20050131).orElseThrow().shares());
		assertTrue(fundamentals.at("PLOTHER00001", 20050131).isEmpty());
	}

	@Test
	void shouldTakeIsinOfTheSameNameInNeighbouringMonth() throws IOException {
		kap("200501", "1;;OLDNAME;10;100;25;1;50;10;2;---");
		kap("200502", "1;;OLDNAME;10;100;25;1;50;10;2;---");

		GpwFundamentals fundamentals = read(series("PLFIRST00001", "FIRST", 20050131, 10.0, 20050228, 10.0),
				series("PLSECND00001", "SECOND", 20050131, 10.0, 20050228, 30.0));

		assertEquals(20050131, fundamentals.at("PLFIRST00001", 20050131).orElseThrow().asOf());
		assertTrue(fundamentals.at("PLSECND00001", 20050131).isEmpty());
	}

	@Test
	void shouldSkipRowsWithoutIsin() throws IOException {
		kap("200501", "1;;AMBIGUOUS;10;100;25;1;50;10;2;---");

		GpwFundamentals fundamentals = read(series("PLFIRST00001", "FIRST", 20050131, 10.0),
				series("PLSECND00001", "SECOND", 20050131, 10.0));

		assertTrue(fundamentals.at("PLFIRST00001", 20050131).isEmpty());
		assertTrue(messages.contains("kap: 1 rows without ISIN skipped"), messages.toString());
	}

	@Test
	void shouldReadIndicatorsWithSharesInUnitsAndMissingValues() throws IOException {
		Files.createDirectories(raw.resolve("indicators"));
		Files.writeString(raw.resolve("indicators/20261214.csv"), "Lp;Kod;Nazwa;Sektor;Liczba wyemitowanych akcji;"
				+ "Wartość rynkowa (mln zł);Wartość księgowa (mln zł);Raport finansowy Data;Raport finansowy Typ;C/WK;C/Z;"
				+ "Stopa dywidendy (%)\n1;PLPKO0000016;PKOBP;111 ?;1 250 000 000;133 825,00;57 149,00;2026-09-30;H;2,34;12,20;5,70\n"
				+ "2;ES0105375002;AMREST;631 ?;219 554 183;1 888,17;1 613,05;2026-09-30;H;1,17;x;3,50\n");

		GpwFundamentals fundamentals = read();

		assertEquals(new GpwFundamental(20261214, 1250, 133825, 12.2, 2.34), fundamentals.at("PLPKO0000016", 20261214).orElseThrow());
		GpwFundamental amrest = fundamentals.at("ES0105375002", 20261215).orElseThrow();
		assertEquals(219.554183, amrest.shares(), 1e-9);
		assertTrue(Double.isNaN(amrest.priceToEarnings()));
	}

	@Test
	void shouldPreferRowMatchedByNameOverRowMatchedByPriceForTheSameIsin() throws IOException {
		kap("200605", "49;;OTHERNAME;25,17;952;241;0,28;295,43;18,6;3,22;---", "217;;SUWARY;0,84;32;8;0,01;20,93;8,9;1,52;---");

		GpwFundamentals fundamentals = read(series("PLSUWAR00014", "SUWARY", 20060531, 37.8));

		assertEquals(0.84, fundamentals.at("PLSUWAR00014", 20060531).orElseThrow().shares());
		assertTrue(messages.contains("kap: 1 rows matched by price skipped, their ISIN has a row matched by name or ISIN in the same month"),
				messages.toString());
	}

	@Test
	void shouldDivideSharesGivenInUnitsAndSwapRatiosWhenFirstOneIsPriceToBook() throws IOException {
		kap("202605", "1;PLPKO0000016;PKOBP;1250000000;128750;30421.53;9.89;59880;2.15;12;5.3",
				"2;PLPKN0000018;PKNORLEN;1160942049;164575.14;38886.43;12.64;147974;1.11;25.5;4.2");

		GpwFundamentals fundamentals = read(series("PLPKO0000016", "PKOBP", 20260529, 103.0),
				series("PLPKN0000018", "PKNORLEN", 20260529, 141.76));

		assertEquals(new GpwFundamental(20260529, 1250, 128750, 12, 2.15), fundamentals.at("PLPKO0000016", 20260529).orElseThrow());
		assertEquals(1160.942049, fundamentals.at("PLPKN0000018", 20260529).orElseThrow().shares(), 1e-9);
		assertTrue(messages.contains("kap 2026-05: number of shares given in units, divided by 1 000 000"), messages.toString());
		assertTrue(messages.contains("kap 2026-05: C/Z and C/WK columns swapped"), messages.toString());
	}

	@Test
	void shouldSwapOnlyRatiosWhenSharesAreInMillions() throws IOException {
		kap("202601", "1;PLPKO0000016;PKOBP;1250;125250;29724.31;9.6;59880;2.09;11.1;5.6");

		GpwFundamentals fundamentals = read(series("PLPKO0000016", "PKOBP", 20260130, 100.2));

		assertEquals(new GpwFundamental(20260130, 1250, 125250, 11.1, 2.09), fundamentals.at("PLPKO0000016", 20260130).orElseThrow());
		assertEquals(List.of("kap 2026-01: C/Z and C/WK columns swapped"),
				messages.stream().filter(message -> message.startsWith("kap 2026-01")).toList());
	}

	@Test
	void shouldGiveSourcesBeforeAndFromADay() throws IOException {
		kap("201801", "1;PLPKO0000016;PKOBP;1250;57075;13756.99;8.22;35352;19.8;1.61;---");
		kap("201802", "1;PLPKO0000016;PKOBP;1250;55000;13756.99;8.22;35352;19.0;1.55;---");

		GpwFundamentals fundamentals = read(series("PLPKO0000016", "PKOBP", 20180131, 45.66, 20180228, 44.0));

		assertEquals(20180131, fundamentals.before("PLPKO0000016", 20180228).orElseThrow().asOf());
		assertEquals(20180228, fundamentals.from("PLPKO0000016", 20180201).orElseThrow().asOf());
		assertEquals(20180228, fundamentals.from("PLPKO0000016", 20180228).orElseThrow().asOf());
	}

	private GpwFundamentals read(GpwIsinSeries... stocks) throws IOException {
		return GpwFundamentals.read(raw, List.of(stocks), messages);
	}

	private void kap(String month, String... rows) throws IOException {
		Files.createDirectories(raw.resolve("kap"));
		Files.writeString(raw.resolve("kap/" + month + ".csv"), GpwRawFiles.KAP_HEADER + "\n" + String.join("\n", rows) + "\n");
	}

	static GpwIsinSeries series(String isin, String name, Object... timesAndCloses) {
		List<GpwRawRow> rows = new ArrayList<>();
		for (int i = 0; i < timesAndCloses.length; i += 2) {
			double close = (double) timesAndCloses[i + 1];
			rows.add(new GpwRawRow(name, (int) timesAndCloses[i], isin, "PLN", close, close, close, close, 0, 100, 1, close / 10));
		}
		return new GpwIsinSeries(isin, rows);
	}
}
