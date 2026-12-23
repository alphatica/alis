package com.alphatica.alis.data.gpw.download;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpwXlsDayTest {

	private static final LocalDate DAY = LocalDate.of(2026, 12, 11);

	@Test
	void shouldWriteStockCellsLikeTheArchivePage() throws IOException {
		byte[] xls = GpwXlsTestFiles.xls(DAY, new GpwXlsTestFiles.Quote("PKOBP", "PLPKO0000016", "PLN", 108, 108.08, 106.02, 106.9,
				-2.23, 2_550_793, 14_566, 273_175.4));

		List<GpwXlsDay.Line> lines = GpwXlsDay.parse(xls, GpwInstrumentType.STOCK);

		assertEquals(List.of(new GpwXlsDay.Line("PKOBP", List.of("11-12-2026", "PLPKO0000016", "PLN", "108,0000", "108,0800",
				"106,0200", "106,9000", "-2,23", "2 550 793", "14 566", "273 175,40"))), lines);
	}

	@Test
	void shouldWriteIndexPricesWithTwoDecimalsAndEncodeName() throws IOException {
		byte[] xls = GpwXlsTestFiles.xls(DAY, new GpwXlsTestFiles.Quote("WIGTECHTR ", "PL9999998583", "", 1351.5, 1353.02,
				1351.5, 1353.02, 0.17, 0, 0, 3310.06));

		List<GpwXlsDay.Line> lines = GpwXlsDay.parse(xls, GpwInstrumentType.INDEX);

		assertEquals(List.of(new GpwXlsDay.Line("WIGTECHTR%C2%A0", List.of("11-12-2026", "PL9999998583", "", "1 351,50", "1 353,02",
				"1 351,50", "1 353,02", "0,17", "0", "0", "3 310,06"))), lines);
	}

	@Test
	void shouldLeaveBlankCloseAndChangeOfStockEmpty() throws IOException {
		byte[] xls = GpwXlsTestFiles.xls(DAY, new GpwXlsTestFiles.Quote("PKOBP", "PLPKO0000016", "PLN", 108, 108.08, 106.02, Double.NaN,
				Double.NaN, Double.NaN, 14_566, 273_175.4));

		List<GpwXlsDay.Line> lines = GpwXlsDay.parse(xls, GpwInstrumentType.STOCK);

		assertEquals(List.of(new GpwXlsDay.Line("PKOBP", List.of("11-12-2026", "PLPKO0000016", "PLN", "108,0000", "108,0800",
				"106,0200", "", "", "0", "14 566", "273 175,40"))), lines);
	}

	@Test
	void shouldReadBlankIndexCellsAsZeroLikeTheArchivePage() throws IOException {
		byte[] xls = GpwXlsTestFiles.xls(DAY, new GpwXlsTestFiles.Quote("CEEplus", "PL9999998948", "PLN", Double.NaN, Double.NaN,
				Double.NaN, 2335.59, -0.71, Double.NaN, Double.NaN, Double.NaN));

		List<GpwXlsDay.Line> lines = GpwXlsDay.parse(xls, GpwInstrumentType.INDEX);

		assertEquals(List.of(new GpwXlsDay.Line("CEEplus", List.of("11-12-2026", "PL9999998948", "PLN", "0,00", "0,00", "0,00",
				"2 335,59", "-0,71", "0", "0", "0,00"))), lines);
	}

	@Test
	void shouldRejectSheetWithoutHeader() throws IOException {
		try (HSSFWorkbook workbook = new HSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			workbook.createSheet("notowania");
			workbook.write(out);
			byte[] xls = out.toByteArray();

			IOException e = assertThrows(IOException.class, () -> GpwXlsDay.parse(xls, GpwInstrumentType.STOCK));
			assertEquals("No header row in the sheet", e.getMessage());
		}
	}

	@Test
	void shouldRecogniseXlsAndDayWithoutSession() {
		byte[] xls = GpwXlsTestFiles.xls(DAY);
		byte[] noData = "<html><p>Brak danych dla wybranych kryteriów.</p></html>".getBytes(StandardCharsets.UTF_8);
		byte[] other = "<html>error</html>".getBytes(StandardCharsets.UTF_8);

		assertTrue(GpwXlsDay.isXls(xls));
		assertFalse(GpwXlsDay.isNoSession(xls));
		assertTrue(GpwXlsDay.isNoSession(noData));
		assertFalse(GpwXlsDay.isXls(noData));
		assertFalse(GpwXlsDay.isXls(other) || GpwXlsDay.isNoSession(other));
	}

	@Test
	void shouldGroupThousandsAndKeepSign() {
		assertEquals("0,00", GpwXlsNumbers.format(new BigDecimal("0.00")));
		assertEquals("-56,90", GpwXlsNumbers.format(new BigDecimal("-56.90")));
		assertEquals("999", GpwXlsNumbers.format(new BigDecimal("999")));
		assertEquals("1 000", GpwXlsNumbers.format(new BigDecimal("1000")));
		assertEquals("-1 234 567,8900", GpwXlsNumbers.format(new BigDecimal("-1234567.8900")));
	}
}
