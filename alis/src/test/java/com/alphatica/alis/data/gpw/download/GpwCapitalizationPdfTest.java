package com.alphatica.alis.data.gpw.download;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import static com.alphatica.alis.data.gpw.download.GpwStatisticsTestFiles.PDF_TITLE;
import static com.alphatica.alis.data.gpw.download.GpwStatisticsTestFiles.kapPdf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpwCapitalizationPdfTest {

	private static final List<String> PKO = List.of("1", "PKOBP", "1 000,00", "45 860", "13 672", "12,10", "12 847,91", "14,40", "3,57",
			"2,1");
	private static final List<String> PEKAO = List.of("2", "PEKAO", "262,21", "43 134", "12 860", "11,38", "15 807,30", "15,40", "2,73",
			"5,8");

	@Test
	void shouldReadCellsAsPrintedWithEmptyIsin() throws IOException {
		byte[] pdf = kapPdf(PDF_TITLE, List.of(PKO, PEKAO));

		assertEquals(List.of(
				List.of("1", "", "PKOBP", "1 000,00", "45 860", "13 672", "12,10", "12 847,91", "14,40", "3,57", "2,1"),
				List.of("2", "", "PEKAO", "262,21", "43 134", "12 860", "11,38", "15 807,30", "15,40", "2,73", "5,8")),
				GpwCapitalizationPdf.parse(pdf));
	}

	@Test
	void shouldPlaceValuesInTheirColumnsWhenCellsAreMissing() throws IOException {
		List<String> withoutDividend = List.of("3", "LOTOS", "113,70", "4 605", "1 154", "1,65", "3 903,64", "8,0", "1,18", "");
		List<String> withoutEarnings = List.of("4", "WSIP", "31,25", "267", "69", "0,09", "198,83", "", "1,34", "---");

		List<List<String>> rows = GpwCapitalizationPdf.parse(kapPdf(PDF_TITLE, List.of(PKO, PEKAO, withoutDividend, withoutEarnings)));

		assertEquals(List.of("3", "", "LOTOS", "113,70", "4 605", "1 154", "1,65", "3 903,64", "8,0", "1,18", ""), rows.get(2));
		assertEquals(List.of("4", "", "WSIP", "31,25", "267", "69", "0,09", "198,83", "", "1,34", "---"), rows.get(3));
	}

	@Test
	void shouldJoinTablePagesAndSkipOtherPages() throws IOException {
		byte[] pdf = kapPdf(PDF_TITLE, List.of(PKO), List.of(PEKAO));
		byte[] other = kapPdf("Shares turnover", List.of(PKO));

		assertEquals(2, GpwCapitalizationPdf.parse(pdf).size());
		assertThrows(IOException.class, () -> GpwCapitalizationPdf.parse(other));
	}

	@Test
	void shouldRejectTableWithGapInNumbers() {
		List<String> third = Arrays.asList("3", "KGHM", "200,00", "20 000", "5 963", "5,28", "10 329,86", "5,00", "1,94", "17,0");

		IOException e = assertThrows(IOException.class, () -> GpwCapitalizationPdf.parse(kapPdf(PDF_TITLE, List.of(PKO, third))));

		assertEquals("row 2 has number 3", e.getMessage());
	}

	@Test
	void shouldTellCompletePdfFromTruncated() {
		byte[] pdf = kapPdf(PDF_TITLE, List.of(PKO));

		assertTrue(GpwCapitalizationPdf.isComplete(pdf));
		assertFalse(GpwCapitalizationPdf.isComplete(Arrays.copyOf(pdf, pdf.length - 10)));
		assertFalse(GpwCapitalizationPdf.isComplete(GpwStatisticsTestFiles.NOT_FOUND));
	}
}
