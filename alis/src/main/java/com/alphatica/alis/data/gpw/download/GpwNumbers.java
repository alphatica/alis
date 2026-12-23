package com.alphatica.alis.data.gpw.download;

import java.time.YearMonth;

final class GpwNumbers {

	private static final int DATE_LENGTH = 10;
	private static final int MONTHS = 12;
	private static final int MAX_EXACT_DIGITS = 15;
	private static final double[] POWERS_OF_TEN = {1e0, 1e1, 1e2, 1e3, 1e4, 1e5, 1e6, 1e7, 1e8, 1e9, 1e10, 1e11, 1e12, 1e13, 1e14, 1e15};

	private GpwNumbers() {
	}

	static int parseDate(String text) {
		if (text.length() != DATE_LENGTH || text.charAt(2) != '-' || text.charAt(5) != '-') {
			throw new IllegalArgumentException("invalid date '" + text + "'");
		}
		int year = digits(text, 6, DATE_LENGTH);
		int month = digits(text, 3, 5);
		int day = digits(text, 0, 2);
		if (!isCalendarDate(year, month, day)) {
			throw new IllegalArgumentException("invalid date '" + text + "'");
		}
		return year * 10_000 + month * 100 + day;
	}

	private static boolean isCalendarDate(int year, int month, int day) {
		return month >= 1 && month <= MONTHS && day >= 1 && day <= YearMonth.of(year, month).lengthOfMonth();
	}

	static double parseNumber(String text) {
		boolean negative = text.startsWith("-");
		int comma = text.indexOf(',');
		long[] number = mantissa(text, negative ? 1 : 0, comma);
		if (number.length == 0) {
			return Double.NaN;
		}
		if (number[1] > MAX_EXACT_DIGITS) {
			return Double.parseDouble(text.replace(" ", "").replace(',', '.'));
		}
		double value = number[0] / POWERS_OF_TEN[comma < 0 ? 0 : text.length() - comma - 1];
		return negative ? -value : value;
	}

	private static long[] mantissa(String text, int start, int comma) {
		int end = comma < 0 ? text.length() : comma;
		if (start >= end || !isDigit(text.charAt(start)) || comma == text.length() - 1) {
			return new long[0];
		}
		long[] number = {0, 0};
		boolean valid = append(number, text, start, end, true) && (comma < 0 || append(number, text, comma + 1, text.length(), false));
		return valid ? number : new long[0];
	}

	private static boolean append(long[] number, String text, int from, int to, boolean spaces) {
		for (int index = from; index < to; index++) {
			char c = text.charAt(index);
			if (isDigit(c)) {
				number[0] = number[0] * 10 + c - '0';
				number[1]++;
			} else if (c != ' ' || !spaces) {
				return false;
			}
		}
		return true;
	}

	private static int digits(String text, int from, int to) {
		int value = 0;
		for (int index = from; index < to; index++) {
			char c = text.charAt(index);
			if (!isDigit(c)) {
				throw new IllegalArgumentException("invalid date '" + text + "'");
			}
			value = value * 10 + c - '0';
		}
		return value;
	}

	private static boolean isDigit(char c) {
		return c >= '0' && c <= '9';
	}
}
