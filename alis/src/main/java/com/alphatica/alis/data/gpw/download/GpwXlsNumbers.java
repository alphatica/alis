package com.alphatica.alis.data.gpw.download;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;

final class GpwXlsNumbers {

	private GpwXlsNumbers() {
	}

	static String number(Cell cell, int decimals) throws IOException {
		BigDecimal value;
		if (cell == null || cell.getCellType() == CellType.BLANK) {
			value = BigDecimal.ZERO;
		} else if (cell.getCellType() == CellType.NUMERIC) {
			value = new BigDecimal(Double.toString(cell.getNumericCellValue()));
		} else {
			try {
				value = new BigDecimal(GpwXlsDay.text(cell).replace(" ", "").replace(',', '.'));
			} catch (NumberFormatException e) {
				throw new IOException("Invalid number '" + GpwXlsDay.text(cell) + "'", e);
			}
		}
		return format(value.setScale(decimals, RoundingMode.HALF_UP));
	}

	static String format(BigDecimal value) {
		String plain = value.abs().toPlainString();
		int dot = plain.indexOf('.');
		String integer = dot < 0 ? plain : plain.substring(0, dot);
		StringBuilder grouped = new StringBuilder();
		for (int i = 0; i < integer.length(); i++) {
			if (i > 0 && (integer.length() - i) % 3 == 0) {
				grouped.append(' ');
			}
			grouped.append(integer.charAt(i));
		}
		String fraction = dot < 0 ? "" : "," + plain.substring(dot + 1);
		return (value.signum() < 0 ? "-" : "") + grouped + fraction;
	}
}
