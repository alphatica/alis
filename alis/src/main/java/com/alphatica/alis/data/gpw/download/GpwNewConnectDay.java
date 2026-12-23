package com.alphatica.alis.data.gpw.download;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

final class GpwNewConnectDay {

	static final int FIRST_SESSION = 20070830;
	static final String INDICATORS_HEADER = "Lp;Kod;Nazwa;Sektor;Liczba wyemitowanych akcji;Wartość rynkowa (mln zł);"
			+ "Wartość księgowa (mln zł);Raport finansowy Data;Raport finansowy Typ;C/WK;C/Z;Stopa dywidendy (%)";

	private static final Logger LOG = LogManager.getLogger(GpwNewConnectDay.class);
	private static final byte[] XLSX_MAGIC = {'P', 'K', 3, 4};
	private static final DateTimeFormatter RAW_DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy");
	private static final String STOCKS_SHEET = "akcje";
	private static final String INDICATORS_SHEET = "wskaźniki spółek";
	private static final String ISIN = "isin code";
	private static final String NAME = "security name";
	private static final String SECTOR = "sector";
	private static final String CURRENCY = "trading currency";
	private static final String CLOSE = "closing price";
	private static final String CHANGE = "change (%)";
	private static final List<String> OPEN_HIGH_LOW = List.of("opening price", "high price", "low price");
	private static final String VOLUME = "volume";
	private static final String TRADES = "number of";
	private static final String TURNOVER = "trading value";
	private static final String SHARES = "number of";
	private static final String MARKET_VALUE = "market value";
	private static final String BOOK_VALUE = "book value";
	private static final String REPORT_DATE = "financial";
	private static final String REPORT_TYPE = "type";
	private static final String PRICE_TO_BOOK = "p/bv";
	private static final String PRICE_TO_EARNINGS = "p/e";
	private static final String DIVIDEND_YIELD = "dividend yield";
	private static final String NO_VALUE = "---";
	private static final String DEFAULT_CURRENCY = "PLN";
	private static final int PRICE_DECIMALS = 4;
	private static final int CHANGE_DECIMALS = 2;
	private static final int TURNOVER_DECIMALS = 2;
	private static final int ISIN_LENGTH = 12;
	private static final BigDecimal THOUSAND = BigDecimal.valueOf(1000);
	private static final BigDecimal MILLION = BigDecimal.valueOf(1_000_000);

	private GpwNewConnectDay() {
	}

	record Day(List<GpwXlsDay.Line> quotes, List<List<String>> indicators) {
	}

	static boolean isWorkbook(byte[] body) {
		return GpwXlsDay.isXls(body) || startsWith(body, XLSX_MAGIC);
	}

	static boolean isMissing(byte[] body) {
		return !isWorkbook(body) && GpwRequester.isComplete(body);
	}

	static Day parse(byte[] content, LocalDate session) throws IOException {
		try (Workbook workbook = open(content)) {
			Sheet stocks = sheet(workbook, STOCKS_SHEET);
			if (stocks == null) {
				throw new IOException("No sheet '" + STOCKS_SHEET + "'");
			}
			Columns columns = Columns.of(stocks);
			String date = session.format(RAW_DATE);
			List<GpwXlsDay.Line> quotes = new ArrayList<>();
			for (Row row : columns.rows(stocks)) {
				quote(row, columns, date).ifPresent(quotes::add);
			}
			Sheet indicatorSheet = sheet(workbook, INDICATORS_SHEET);
			List<List<String>> indicators = indicatorSheet == null ? indicatorsFromStocks(stocks, columns)
					: indicators(indicatorSheet, Columns.of(indicatorSheet));
			return new Day(quotes, indicators);
		} catch (RuntimeException e) {
			throw new IOException("Unreadable NewConnect file of " + session + ": " + e.getMessage(), e);
		}
	}

	private static Sheet sheet(Workbook workbook, String name) {
		for (Sheet sheet : workbook) {
			if (sheet.getSheetName().strip().equalsIgnoreCase(name)) {
				return sheet;
			}
		}
		return null;
	}

	private static Optional<GpwXlsDay.Line> quote(Row row, Columns columns, String date) {
		String isin = columns.text(row, ISIN);
		try {
			BigDecimal close = columns.value(row, CLOSE).orElseThrow(() -> new IllegalArgumentException("no closing price"));
			BigDecimal change = columns.value(row, CHANGE).orElseThrow(() -> new IllegalArgumentException("no change"));
			List<String> cells = new ArrayList<>(GpwRawFiles.PAGE_COLUMNS.size());
			cells.add(date);
			cells.add(isin);
			cells.add(columns.has(CURRENCY) ? columns.text(row, CURRENCY) : DEFAULT_CURRENCY);
			for (String price : OPEN_HIGH_LOW) {
				cells.add(format(columns.value(row, price).orElse(BigDecimal.ZERO), PRICE_DECIMALS));
			}
			cells.add(format(close, PRICE_DECIMALS));
			cells.add(format(change, CHANGE_DECIMALS));
			cells.add(format(columns.value(row, VOLUME).orElse(BigDecimal.ZERO), 0));
			cells.add(format(columns.value(row, TRADES).orElse(BigDecimal.ZERO), 0));
			cells.add(format(columns.value(row, TURNOVER).orElse(BigDecimal.ZERO).divide(THOUSAND), TURNOVER_DECIMALS));
			String name = GpwInstrumentName.ofBytes(columns.text(row, NAME).getBytes(StandardCharsets.UTF_8)).encoded();
			return Optional.of(new GpwXlsDay.Line(name, cells));
		} catch (IllegalArgumentException e) {
			LOG.warn("NewConnect {} {}: {}, row {} skipped", date, isin, e.getMessage(), row.getRowNum() + 1);
			return Optional.empty();
		}
	}

	private static List<List<String>> indicators(Sheet sheet, Columns columns) {
		List<List<String>> rows = new ArrayList<>();
		for (Row row : columns.rows(sheet)) {
			rows.add(List.of(Integer.toString(rows.size() + 1), columns.text(row, ISIN), columns.text(row, NAME),
					columns.text(row, SECTOR), columns.number(row, SHARES), columns.number(row, MARKET_VALUE),
					columns.number(row, BOOK_VALUE), columns.date(row, REPORT_DATE), columns.text(row, REPORT_TYPE),
					columns.number(row, PRICE_TO_BOOK), columns.number(row, PRICE_TO_EARNINGS), columns.number(row, DIVIDEND_YIELD)));
		}
		return rows;
	}

	private static List<List<String>> indicatorsFromStocks(Sheet sheet, Columns columns) {
		List<List<String>> rows = new ArrayList<>();
		for (Row row : columns.rows(sheet)) {
			Optional<BigDecimal> shares = shares(row, columns);
			if (shares.isPresent()) {
				rows.add(List.of(Integer.toString(rows.size() + 1), columns.text(row, ISIN), columns.text(row, NAME),
						columns.text(row, SECTOR), format(shares.get(), 0), columns.number(row, MARKET_VALUE),
						columns.number(row, BOOK_VALUE), "", "", columns.number(row, PRICE_TO_BOOK),
						columns.number(row, PRICE_TO_EARNINGS), columns.number(row, DIVIDEND_YIELD)));
			}
		}
		return rows;
	}

	private static Optional<BigDecimal> shares(Row row, Columns columns) {
		try {
			Optional<BigDecimal> marketValue = columns.value(row, MARKET_VALUE);
			Optional<BigDecimal> close = columns.value(row, CLOSE);
			if (marketValue.isEmpty() || close.isEmpty() || close.get().signum() <= 0) {
				return Optional.empty();
			}
			return Optional.of(marketValue.get().multiply(MILLION).divide(close.get(), 0, RoundingMode.HALF_UP));
		} catch (IllegalArgumentException e) {
			LOG.warn("NewConnect row {}: {}, no indicators", row.getRowNum() + 1, e.getMessage());
			return Optional.empty();
		}
	}

	private static String format(BigDecimal value, int decimals) {
		return GpwXlsNumbers.format(value.setScale(decimals, RoundingMode.HALF_UP));
	}

	private static Workbook open(byte[] content) throws IOException {
		if (GpwXlsDay.isXls(content)) {
			return new HSSFWorkbook(new ByteArrayInputStream(content));
		}
		if (startsWith(content, XLSX_MAGIC)) {
			return new XSSFWorkbook(new ByteArrayInputStream(content));
		}
		throw new IOException("Not an .xls or .xlsx file");
	}

	private static boolean startsWith(byte[] body, byte[] prefix) {
		if (body.length < prefix.length) {
			return false;
		}
		for (int i = 0; i < prefix.length; i++) {
			if (body[i] != prefix[i]) {
				return false;
			}
		}
		return true;
	}

	static boolean isIsin(String text) {
		if (text.length() != ISIN_LENGTH || !Character.isDigit(text.charAt(ISIN_LENGTH - 1))) {
			return false;
		}
		for (int i = 0; i < ISIN_LENGTH - 1; i++) {
			char c = text.charAt(i);
			boolean letter = c >= 'A' && c <= 'Z';
			if (!letter && (i < 2 || c < '0' || c > '9')) {
				return false;
			}
		}
		return true;
	}

	private record Columns(int headerRow, Map<String, Integer> indexes) {

		static Columns of(Sheet sheet) throws IOException {
			for (int index = sheet.getFirstRowNum(); index < sheet.getLastRowNum(); index++) {
				Map<String, Integer> labels = labels(sheet.getRow(index), sheet.getRow(index + 1));
				Integer isin = labels.get(ISIN);
				if (isin != null && GpwXlsDay.text(sheet.getRow(index).getCell(isin)).toLowerCase(Locale.ROOT).startsWith("isin")) {
					return new Columns(index, labels);
				}
			}
			throw new IOException("No '" + ISIN + "' header in sheet '" + sheet.getSheetName() + "'");
		}

		private static Map<String, Integer> labels(Row first, Row second) {
			Map<String, Integer> labels = new HashMap<>();
			if (first == null) {
				return labels;
			}
			int last = Math.max(first.getLastCellNum(), second == null ? 0 : second.getLastCellNum());
			for (int column = 0; column < last; column++) {
				String label = collapse(GpwXlsDay.text(first.getCell(column)) + " "
						+ (second == null ? "" : GpwXlsDay.text(second.getCell(column)))).toLowerCase(Locale.ROOT);
				if (!label.isEmpty()) {
					labels.putIfAbsent(label, column);
				}
			}
			return labels;
		}

		private static String collapse(String text) {
			StringBuilder collapsed = new StringBuilder(text.length());
			boolean space = false;
			for (int i = 0; i < text.length(); i++) {
				char c = text.charAt(i);
				if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
					space = !collapsed.isEmpty();
				} else {
					if (space) {
						collapsed.append(' ');
					}
					collapsed.append(c);
					space = false;
				}
			}
			return collapsed.toString();
		}

		List<Row> rows(Sheet sheet) {
			List<Row> rows = new ArrayList<>();
			for (int index = headerRow + 2; index <= sheet.getLastRowNum(); index++) {
				Row row = sheet.getRow(index);
				if (row != null && isIsin(text(row, ISIN))) {
					rows.add(row);
				}
			}
			return rows;
		}

		boolean has(String name) {
			return index(name) >= 0;
		}

		String text(Row row, String name) {
			int index = index(name);
			return index < 0 ? "" : GpwXlsDay.text(row.getCell(index));
		}

		Optional<BigDecimal> value(Row row, String name) {
			String text = text(row, name);
			if (text.isEmpty() || NO_VALUE.equals(text)) {
				return Optional.empty();
			}
			try {
				return Optional.of(new BigDecimal(text.replace(" ", "").replace(',', '.')));
			} catch (NumberFormatException e) {
				throw new IllegalArgumentException("invalid " + name + " '" + text + "'", e);
			}
		}

		String number(Row row, String name) {
			int index = index(name);
			Cell cell = index < 0 ? null : row.getCell(index);
			if (cell == null || cell.getCellType() != CellType.NUMERIC) {
				return GpwXlsDay.text(cell);
			}
			return GpwXlsNumbers.format(new BigDecimal(Double.toString(cell.getNumericCellValue())).stripTrailingZeros());
		}

		String date(Row row, String name) {
			int index = index(name);
			Cell cell = index < 0 ? null : row.getCell(index);
			if (cell != null && cell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
				return cell.getLocalDateTimeCellValue().toLocalDate().toString();
			}
			return GpwXlsDay.text(cell);
		}

		private int index(String name) {
			Integer exact = indexes.get(name);
			if (exact != null) {
				return exact;
			}
			return indexes.entrySet().stream()
					.filter(entry -> entry.getKey().startsWith(name + " "))
					.mapToInt(Map.Entry::getValue)
					.min()
					.orElse(-1);
		}
	}
}
