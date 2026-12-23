package com.alphatica.alis.data.gpw.download;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class GpwNewConnectTestFiles {

	static final List<List<Object>> MODERN_HEADER = List.of(
			cells("", "", "", "", "", "", "", "", "", "", "", "Waluta", "Kurs", "Kurs", "Zmiana", "Kurs", "Kurs", "Kurs", "Kurs",
					"Kurs", "Liczba", "Wolumen", "Wartość"),
			cells("na", "", "", "", "", "Sektor", "notowań", "Segment", "Kod ISIN", "Nazwa", "", "Skrót", "notowania", "zamknięcia",
					"odniesienia", "(%)", "otwarcia", "min.", "maks.", "ostatni", "średni", "transakcji", "(szt.)", "obrotu"),
			cells("papierach", "", "", "", "", "Sector", "Trading", "Segment", "ISIN code", "Security", "", "Ticker", "Trading",
					"Closing", "Reference", "Change", "Opening", "Low", "High", "Last", "Average", "Number", "Volume", "Trading"),
			cells("Corporate", "", "", "", "", "", "system", "", "", "name", "", "", "currency", "price", "price", "(%)", "price",
					"price", "price", "price", "price", "of", "", "value"),
			cells("actions", "", "", "", "", "", "", "", "", "", "", "", "", "", "", "", "", "", "", "", "", "trades", "", ""));
	static final List<List<Object>> OLD_HEADER = List.of(
			cells("", "", "", "Kurs", "Zmiana", "Kurs", "Kurs", "Kurs", "", "", "Wartość", "Wartość", "Wartość", "", "", "Stopa"),
			cells("Kod ISIN", "Sektor", "Nazwa", "(zł)", "(%)", "(zł)", "(zł)", "(zł)", "transakcji", "(szt.)", "(zł)", "(mln zł)",
					"(mln zł)", "C/WK", "C/Z", "(%)"),
			cells("ISIN code", "Sector", "Security", "Closing", "Change", "Opening", "Low", "High", "Number", "Volume", "Trading",
					"Market", "Book", "P/BV", "P/E", "Dividend"),
			cells("", "", "name", "price", "(%)", "price ", "price ", "price ", "of", "", "value", "value", "value", "", "", "yield"));
	static final List<List<Object>> INDICATORS_HEADER = List.of(
			cells("ISIN", "Sektor", "Nazwa", "akcji", "(mln zł)", "(mln zł)", "Data", "Typ", "C/WK", "C/Z /1", "(%)"),
			cells("ISIN", "Sector", "Security", "Number", "Market value", "Book value", " Financial raport", "", "P/BV", "P/E /1",
					"Dividend"),
			cells("code", "", "name", "of", "(PLN mil.)", "(PLN mil.)", "Date", "Type", "", "", "yield"),
			cells("", "", "", "outstanding shares", "", "", "", "", "", "", "(%)"),
			cells("Spółki krajowe / Domestic companies"));

	private GpwNewConnectTestFiles() {
	}

	static final String URL_PREFIX = "https://newconnect.pl/pub/NEWCONNECT/statystyki/statystyki_dzienne/NC_";
	static final byte[] PAGE_404 = "<!DOCTYPE html><html><head><title>404</title></head><body>page-404</body></html>"
			.getBytes(StandardCharsets.UTF_8);

	static byte[] day(String isin, String name, double close) {
		List<List<Object>> stocks = new ArrayList<>(MODERN_HEADER);
		stocks.add(modernRow(isin, name, close, 0.0, close, close, close, 1.0, 100.0, close * 100));
		return workbook(false, stocks, null);
	}

	static List<Object> cells(Object... values) {
		return new ArrayList<>(Arrays.asList(values));
	}

	static List<Object> modernRow(String isin, String name, Object close, Object change, Object open, Object low, Object high,
								  Object trades, Object volume, Object value) {
		return cells("", "", "", "", "", 650.0, "C", "NB", isin, name, "", "TCK", "PLN", close, 1.0, change, open, low, high,
				close, close, trades, volume, value);
	}

	static List<Object> indicatorRow(String isin, String name, Object... values) {
		List<Object> row = cells(isin, 650.0, name);
		row.addAll(Arrays.asList(values));
		return row;
	}

	static byte[] workbook(boolean xlsx, List<List<Object>> stocks, List<List<Object>> indicators) {
		try (Workbook workbook = xlsx ? new XSSFWorkbook() : new HSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			fill(workbook.createSheet("akcje"), stocks);
			if (indicators != null) {
				fill(workbook.createSheet("wskaźniki spółek"), indicators);
			}
			workbook.createSheet("legenda").createRow(0).createCell(0).setCellValue("ISIN code");
			workbook.write(out);
			return out.toByteArray();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static void fill(Sheet sheet, List<List<Object>> rows) {
		sheet.createRow(0).createCell(0).setCellValue("Akcje / Shares");
		for (int r = 0; r < rows.size(); r++) {
			Row row = sheet.createRow(r + 2);
			List<Object> values = rows.get(r);
			for (int c = 0; c < values.size(); c++) {
				Object value = values.get(c);
				if (value instanceof Double number) {
					row.createCell(c).setCellValue(number);
				} else if (!"".equals(value)) {
					row.createCell(c).setCellValue((String) value);
				}
			}
		}
	}
}
