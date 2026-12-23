package com.alphatica.alis.data.gpw.download;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

final class GpwCapitalizationSheet {

	static final String SHEET = "kap";
	private static final int COLUMNS = 11;
	private static final String ISIN = "ISIN";
	private static final String NUMBER = "Lp";

	private GpwCapitalizationSheet() {
	}

	static boolean isReadable(byte[] body) {
		if (!GpwXlsDay.isXls(body)) {
			return false;
		}
		try {
			parse(body);
			return true;
		} catch (IOException | RuntimeException e) {
			return false;
		}
	}

	static List<List<String>> parse(byte[] xls) throws IOException {
		try (HSSFWorkbook workbook = new HSSFWorkbook(new ByteArrayInputStream(xls))) {
			Sheet sheet = workbook.getSheet(SHEET);
			if (sheet == null) {
				throw new IOException("No sheet '" + SHEET + "'");
			}
			return rows(sheet);
		}
	}

	private static List<List<String>> rows(Sheet sheet) throws IOException {
		Boolean withIsin = null;
		List<List<String>> rows = new ArrayList<>();
		for (Row row : sheet) {
			List<String> cells = cells(row);
			if (withIsin == null) {
				withIsin = header(cells);
			} else if (isData(cells)) {
				rows.add(withIsin ? List.copyOf(cells.subList(0, COLUMNS)) : withEmptyIsin(cells));
			}
		}
		if (withIsin == null) {
			throw new IOException("No header row in sheet '" + SHEET + "'");
		}
		return rows;
	}

	private static Boolean header(List<String> cells) {
		return cells.getFirst().startsWith(NUMBER) ? Boolean.valueOf(cells.contains(ISIN)) : null;
	}

	private static List<String> cells(Row row) {
		List<String> cells = new ArrayList<>();
		for (int column = 0; column < Math.max(COLUMNS, row.getLastCellNum()); column++) {
			cells.add(GpwXlsDay.text(row.getCell(column)));
		}
		return cells;
	}

	private static boolean isData(List<String> cells) {
		String number = cells.getFirst();
		return !number.isEmpty() && number.chars().allMatch(Character::isDigit) && !cells.get(1).isEmpty();
	}

	private static List<String> withEmptyIsin(List<String> cells) {
		List<String> row = new ArrayList<>(COLUMNS);
		row.add(cells.getFirst());
		row.add("");
		row.addAll(cells.subList(1, COLUMNS - 1));
		return List.copyOf(row);
	}
}
