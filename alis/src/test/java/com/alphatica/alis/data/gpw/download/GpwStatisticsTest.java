package com.alphatica.alis.data.gpw.download;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import static com.alphatica.alis.data.gpw.download.GpwStatisticsTestFiles.INDICATORS_URL;
import static com.alphatica.alis.data.gpw.download.GpwStatisticsTestFiles.MONTHLY_URL;
import static com.alphatica.alis.data.gpw.download.GpwStatisticsTestFiles.NOT_FOUND;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpwStatisticsTest {

	private static final LocalDate TODAY = LocalDate.of(2014, 4, 10);
	private static final byte[] FEBRUARY = GpwStatisticsTestFiles.kap(false, List.of(
			List.of(1, "PKOBP", 1250, 51000, 12037.39, 8.63, 24451.61, 16.1, 2.09, 4.4)));

	@TempDir
	Path gpw;

	private final GpwRequesterTest.FakeHttp http = new GpwRequesterTest.FakeHttp();
	private final ByteArrayOutputStream log = new ByteArrayOutputStream();
	private final List<String> reports = new ArrayList<>();
	private long now = 1_000_000;

	@Test
	void shouldListMonthsMissingInRawUpToLastMonth() throws IOException {
		pdfMonthsInRaw();
		Files.writeString(gpw.resolve("raw/kap/201401.csv"), GpwRawFiles.KAP_HEADER + "\n");

		assertEquals(List.of(YearMonth.of(2014, 2), YearMonth.of(2014, 3)), GpwStatistics.missingMonths(gpw, TODAY));
		assertEquals(154, GpwStatistics.missingMonths(gpw, LocalDate.of(2026, 12, 14)).size());
		assertEquals(263, GpwStatistics.missingMonths(gpw.resolve("other"), LocalDate.of(2026, 12, 14)).size());
	}

	@Test
	void shouldSavePublishedMonthsAndSkipTheOthers() throws IOException {
		pdfMonthsInRaw();
		http.answer(MONTHLY_URL.formatted("201401"), FEBRUARY);
		http.answer(MONTHLY_URL.formatted("201402"), FEBRUARY);
		http.answer(MONTHLY_URL.formatted("201403"), NOT_FOUND);

		statistics().monthly(new GpwPageCache(gpw.resolve("cache")));

		assertEquals(GpwRawFiles.KAP_HEADER + "\n1;;PKOBP;1250;51000;12037.39;8.63;24451.61;16.1;2.09;4.4\n",
				Files.readString(gpw.resolve("raw/kap/201402.csv")));
		assertTrue(Files.exists(gpw.resolve("raw/kap/201401.csv")));
		assertFalse(Files.exists(gpw.resolve("raw/kap/201403.csv")));
		assertTrue(log.toString(StandardCharsets.UTF_8).contains("201403: not published"));
		assertEquals(List.of("MONTHLY 0/3 -1", "MONTHLY 1/3 0", "MONTHLY 2/3 2", "MONTHLY 3/3 0"), reports);
	}

	@Test
	void shouldNotAskAgainForMonthsInCache() throws IOException {
		pdfMonthsInRaw();
		GpwPageCache cache = new GpwPageCache(gpw.resolve("cache"));
		cache.write("monthly/201401.xls", FEBRUARY);
		cache.write("monthly/201402.xls", FEBRUARY);
		http.answer(MONTHLY_URL.formatted("201403"), FEBRUARY);

		statistics().monthly(cache);

		assertEquals(List.of(MONTHLY_URL.formatted("201403")), http.requests);
		assertTrue(Files.exists(gpw.resolve("raw/kap/201403.csv")));
	}

	@Test
	void shouldSaveIndicatorsUnderLastSession() throws IOException {
		http.answer(INDICATORS_URL, GpwStatisticsTestFiles.indicatorsPage(
				GpwStatisticsTestFiles.indicatorsRow("1", "PLPKO0000016", "PKOBP", "1&nbsp;250&nbsp;000&nbsp;000", "133&nbsp;825,00",
						"12,20"), ""));

		statistics().indicators(20261211);

		assertEquals("Lp;Kod;Nazwa;Sektor;Liczba wyemitowanych akcji;Wartość rynkowa (mln zł);Raport finansowy Data;C/Z\n"
						+ "1;PLPKO0000016;PKOBP;111 ?;1 250 000 000;133 825,00;2026-09-30;12,20\n",
				Files.readString(gpw.resolve("raw/indicators/20261211.csv")));
		assertEquals(List.of("INDICATORS 0/1 -1", "INDICATORS 1/1 0"), reports);
	}

	@Test
	void shouldRecognizeNotPublishedMonth() {
		assertTrue(GpwStatistics.isNotPublished(NOT_FOUND));
		assertFalse(GpwStatistics.isNotPublished(FEBRUARY));
		assertFalse(GpwStatistics.isNotPublished("<html><title>Główny Rynek GPW - 404</title>".getBytes(StandardCharsets.UTF_8)));
	}

	@Test
	void shouldReadPdfMonthsBefore2014() throws IOException {
		http.answer(GpwStatisticsTestFiles.PDF_URL.formatted("200806"), GpwStatisticsTestFiles.kapPdf(GpwStatisticsTestFiles.PDF_TITLE,
				List.of(List.of("1", "PKOBP", "1 000,00", "45 860", "13 672", "12,10", "12 847,91", "14,40", "3,57", "2,1"))));
		http.answer(GpwStatisticsTestFiles.PDF_URL.formatted("200807"), GpwStatisticsTestFiles.kapPdf("Shares turnover",
				List.of(List.of("1", "PKOBP", "1 000,00"))));
		http.answerAll(GpwStatisticsTestFiles.MONTHLY_PREFIX, NOT_FOUND);

		statistics(LocalDate.of(2008, 8, 5)).monthly(new GpwPageCache(gpw.resolve("cache")));

		assertEquals(GpwRawFiles.KAP_HEADER + "\n1;;PKOBP;1 000,00;45 860;13 672;12,10;12 847,91;14,40;3,57;2,1\n",
				Files.readString(gpw.resolve("raw/kap/200806.csv")));
		assertFalse(Files.exists(gpw.resolve("raw/kap/200807.csv")));
		assertTrue(log.toString(StandardCharsets.UTF_8).contains("200807: PDF not read (no capitalisation table)"));
		assertTrue(http.requests.contains(GpwStatisticsTestFiles.PDF_URL.formatted("200501")));
	}

	private void pdfMonthsInRaw() throws IOException {
		Files.createDirectories(gpw.resolve("raw/kap"));
		for (YearMonth month = YearMonth.of(2005, 1); month.isBefore(YearMonth.of(2014, 1)); month = month.plusMonths(1)) {
			Files.writeString(gpw.resolve("raw/kap/%d%02d.csv".formatted(month.getYear(), month.getMonthValue())),
					GpwRawFiles.KAP_HEADER + "\n");
		}
	}

	private GpwStatistics statistics() {
		return statistics(TODAY);
	}

	private GpwStatistics statistics(LocalDate today) {
		PrintStream out = new PrintStream(log, true, StandardCharsets.UTF_8);
		GpwRequester requester = new GpwRequester(http, 3000, () -> 500, () -> now, millis -> now += millis, () -> false, out, url -> {
		});
		return new GpwStatistics(gpw, requester, (stage, done, total, secondsLeft) -> reports.add(stage + " " + done + "/" + total
				+ " " + secondsLeft), out, today);
	}
}
