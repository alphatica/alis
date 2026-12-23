package com.alphatica.alis.data.gpw.download;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class GpwXlsDay {

	static final String NO_DATA = "Brak danych dla wybranych kryteriów.";
	private static final byte[] XLS_MAGIC = {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1};
	private static final DateTimeFormatter PAGE_DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy");
	private static final List<String> COLUMNS = List.of("Data", "ISIN", "Waluta", "Kurs otwarcia", "Kurs max", "Kurs min",
			"Kurs zamknięcia", "Zmiana", "Wolumen", "Liczba Transakcji", "Obrót");
	private static final String NAME = "Nazwa";
	private static final String CLOSE = "Kurs zamknięcia";
	private static final String CHANGE = "Zmiana";
	private static final List<String> REQUIRED_IN_STOCKS = List.of(CLOSE, CHANGE);
	private static final int STOCK_PRICE_DECIMALS = 4;
	private static final int INDEX_PRICE_DECIMALS = 2;

	private GpwXlsDay() {
	}

	static boolean isXls(byte[] body) {
		if (body.length < XLS_MAGIC.length) {
			return false;
		}
		for (int i = 0; i < XLS_MAGIC.length; i++) {
			if (body[i] != XLS_MAGIC[i]) {
				return false;
			}
		}
		return true;
	}

	static boolean isNoSession(byte[] body) {
		return !isXls(body) && new String(body, StandardCharsets.UTF_8).contains(NO_DATA);
	}

	static List<Line> parse(byte[] xls, GpwInstrumentType type) throws IOException {
		boolean stocks = type != GpwInstrumentType.INDEX;
		int priceDecimals = stocks ? STOCK_PRICE_DECIMALS : INDEX_PRICE_DECIMALS;
		try (HSSFWorkbook workbook = new HSSFWorkbook(new ByteArrayInputStream(xls))) {
			Sheet sheet = workbook.getSheetAt(0);
			Row first = sheet.getRow(sheet.getFirstRowNum());
			if (first == null) {
				throw new IOException("No header row in the sheet");
			}
			Map<String, Integer> header = header(first);
			List<Line> lines = new ArrayList<>();
			for (int index = sheet.getFirstRowNum() + 1; index <= sheet.getLastRowNum(); index++) {
				Row row = sheet.getRow(index);
				if (row != null && !text(row.getCell(header.get(NAME))).isEmpty()) {
					lines.add(line(row, header, priceDecimals, stocks));
				}
			}
			return lines;
		}
	}

	private static Map<String, Integer> header(Row row) throws IOException {
		Map<String, Integer> header = new HashMap<>();
		for (Cell cell : row) {
			header.put(text(cell), cell.getColumnIndex());
		}
		for (String column : COLUMNS) {
			if (!header.containsKey(column)) {
				throw new IOException("Column '" + column + "' missing in " + header.keySet());
			}
		}
		if (!header.containsKey(NAME)) {
			throw new IOException("Column '" + NAME + "' missing in " + header.keySet());
		}
		return header;
	}

	private static Line line(Row row, Map<String, Integer> header, int priceDecimals, boolean stocks) throws IOException {
		List<String> cells = new ArrayList<>(COLUMNS.size());
		cells.add(date(row.getCell(header.get("Data"))));
		cells.add(text(row.getCell(header.get("ISIN"))));
		cells.add(text(row.getCell(header.get("Waluta"))));
		for (String price : List.of("Kurs otwarcia", "Kurs max", "Kurs min", CLOSE)) {
			cells.add(number(row, header, price, priceDecimals, stocks));
		}
		cells.add(number(row, header, CHANGE, 2, stocks));
		cells.add(GpwXlsNumbers.number(row.getCell(header.get("Wolumen")), 0));
		cells.add(GpwXlsNumbers.number(row.getCell(header.get("Liczba Transakcji")), 0));
		cells.add(GpwXlsNumbers.number(row.getCell(header.get("Obrót")), 2));
		String name = GpwInstrumentName.ofBytes(text(row.getCell(header.get(NAME))).getBytes(StandardCharsets.UTF_8)).encoded();
		return new Line(name, cells);
	}

	private static String date(Cell cell) throws IOException {
		if (cell != null && cell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
			return cell.getLocalDateTimeCellValue().toLocalDate().format(PAGE_DATE);
		}
		String text = text(cell);
		try {
			return LocalDate.parse(text).format(PAGE_DATE);
		} catch (RuntimeException e) {
			throw new IOException("Invalid date '" + text + "'", e);
		}
	}

	private static String number(Row row, Map<String, Integer> header, String column, int decimals, boolean stocks) throws IOException {
		Cell cell = row.getCell(header.get(column));
		boolean blank = cell == null || cell.getCellType() == CellType.BLANK || text(cell).isEmpty();
		return stocks && blank && REQUIRED_IN_STOCKS.contains(column) ? "" : GpwXlsNumbers.number(cell, decimals);
	}

	static String text(Cell cell) {
		if (cell == null) {
			return "";
		}
		return switch (cell.getCellType()) {
			case STRING -> cell.getStringCellValue().strip();
			case NUMERIC -> new BigDecimal(Double.toString(cell.getNumericCellValue())).stripTrailingZeros().toPlainString();
			default -> "";
		};
	}

	record Line(String name, List<String> cells) {
	}
}
