package com.alphatica.alis.data.gpw.download;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.util.List;

final class GpwXlsTestFiles {

	private static final List<String> HEADER = List.of("Data", "Nazwa", "ISIN", "Waluta", "Kurs otwarcia", "Kurs max", "Kurs min",
			"Kurs zamknięcia", "Zmiana", "Wolumen", "Liczba Transakcji", "Obrót", "Liczba otwartych pozycji",
			"Wartość otwartych pozycji", "Cena nominalna");

	private GpwXlsTestFiles() {
	}

	static Quote quote(String name, String isin, double close, double change, double volume) {
		return new Quote(name, isin, "PLN", close, close, close, close, change, volume, volume > 0 ? 1 : 0, close * volume / 1000);
	}

	static byte[] xls(LocalDate date, Quote... quotes) {
		try (HSSFWorkbook workbook = new HSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			Sheet sheet = workbook.createSheet("notowania");
			Row header = sheet.createRow(0);
			for (int i = 0; i < HEADER.size(); i++) {
				header.createCell(i).setCellValue(HEADER.get(i));
			}
			CellStyle dateStyle = workbook.createCellStyle();
			dateStyle.setDataFormat(workbook.getCreationHelper().createDataFormat().getFormat("yyyy-mm-dd"));
			for (int r = 0; r < quotes.length; r++) {
				Quote quote = quotes[r];
				Row row = sheet.createRow(r + 1);
				row.createCell(0).setCellValue(date);
				row.getCell(0).setCellStyle(dateStyle);
				row.createCell(1).setCellValue(quote.name());
				row.createCell(2).setCellValue(quote.isin());
				row.createCell(3).setCellValue(quote.currency());
				double[] numbers = {quote.open(), quote.high(), quote.low(), quote.close(), quote.change(), quote.volume(),
						quote.trades(), quote.turnover(), 0, 0, 0};
				for (int i = 0; i < numbers.length; i++) {
					if (!Double.isNaN(numbers[i])) {
						row.createCell(4 + i).setCellValue(numbers[i]);
					}
				}
			}
			workbook.write(out);
			return out.toByteArray();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	record Quote(String name, String isin, String currency, double open, double high, double low, double close, double change,
				 double volume, double trades, double turnover) {
	}
}
