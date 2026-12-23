package com.alphatica.alis.data.gpw.download;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpwCapitalizationSheetTest {

	@Test
	void shouldKeepNumbersAsWrittenInTheFile() throws IOException {
		byte[] xls = GpwStatisticsTestFiles.kap(true, List.of(
				List.of(1, "PLPKN0000018", "PKNORLEN", 1160.942049, 141124.12, 31548.8064597903, 9.96783799187605, 148088, 8.7, 0.95,
						6.6),
				List.of(73, "PLZATRM00012", "GRUPAAZOTY", 99.195484, 1362.95, 304.69, 0.0962674898594759, -462.75, "x", "x", "---")));

		assertEquals(List.of(
				List.of("1", "PLPKN0000018", "PKNORLEN", "1160.942049", "141124.12", "31548.8064597903", "9.96783799187605", "148088",
						"8.7", "0.95", "6.6"),
				List.of("73", "PLZATRM00012", "GRUPAAZOTY", "99.195484", "1362.95", "304.69", "0.0962674898594759", "-462.75", "x",
						"x", "---")), GpwCapitalizationSheet.parse(xls));
	}

	@Test
	void shouldLeaveIsinEmptyInSheetsWithoutIt() throws IOException {
		byte[] xls = GpwStatisticsTestFiles.kap(false, List.of(
				List.of(1, "PKOBP", 1250, 51000, 12037.39, 8.63, 24451.61, 16.1, 2.09, 4.4),
				List.of(401, "ADVADIS", 201.46, 4.03, 0.95, 0, -34.48, "x", "x", "---")));

		assertEquals(List.of(
				List.of("1", "", "PKOBP", "1250", "51000", "12037.39", "8.63", "24451.61", "16.1", "2.09", "4.4"),
				List.of("401", "", "ADVADIS", "201.46", "4.03", "0.95", "0", "-34.48", "x", "x", "---")), GpwCapitalizationSheet.parse(xls));
	}

	@Test
	void shouldSkipRowsThatAreNotCompanies() throws IOException {
		byte[] xls = GpwStatisticsTestFiles.kap(true, List.of(
				List.of(1, "PLPKO0000016", "PKOBP", 1250, 140275, 31358.98, 9.9, 57149, 12.8, 2.45, 5.5),
				List.of(),
				List.of("* bez spółek zagranicznych")));

		assertEquals(1, GpwCapitalizationSheet.parse(xls).size());
	}

	@Test
	void shouldRejectWorkbookWithoutKapSheet() {
		byte[] xls = GpwXlsTestFiles.xls(java.time.LocalDate.of(2026, 12, 11));

		assertThrows(IOException.class, () -> GpwCapitalizationSheet.parse(xls));
		assertFalse(GpwCapitalizationSheet.isReadable(xls));
	}

	@Test
	void shouldTellReadableFileFromBrokenOrHtml() {
		byte[] xls = GpwStatisticsTestFiles.kap(true, List.of());

		assertTrue(GpwCapitalizationSheet.isReadable(xls));
		assertFalse(GpwCapitalizationSheet.isReadable(java.util.Arrays.copyOf(xls, xls.length / 2)));
		assertFalse(GpwCapitalizationSheet.isReadable("<html></html>".getBytes(StandardCharsets.UTF_8)));
	}
}
