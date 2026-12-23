package com.alphatica.alis.data.gpw.build;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** Writes quotes as 'time,open,high,low,close,volume', oldest first. */
class GpwCsvWriter {

	public static final String EXTENSION = ".csv";

	public static final String INDICATORS_HEADER = "time,mv,pe,pb";

	private static final String HEADER = "time,open,high,low,close,volume";
	private static final int VOLUME_DIGITS = 6;
	private static final double WHOLE_VOLUME = 100_000;
	private static final int PRICE_DECIMALS = 4;
	private static final int PRICE_DIGITS = 4;
	private static final double SMALL_PRICE = 0.1;

	private final Path directory;

	public GpwCsvWriter(Path directory) {
		this.directory = directory;
	}

	public Path write(String symbol, List<GpwQuoteRow> rows) throws IOException {
		Files.createDirectories(directory);
		Path file = directory.resolve(symbol + EXTENSION);
		StringBuilder text = new StringBuilder(rows.size() * 48);
		text.append(HEADER).append('\n');
		for (GpwQuoteRow row : rows) {
			append(text, row);
		}
		Files.writeString(file, text, StandardCharsets.US_ASCII);
		return file;
	}

	public Path writeIndicators(String symbol, List<GpwIndicatorRow> rows) throws IOException {
		Files.createDirectories(directory);
		Path file = directory.resolve(symbol + EXTENSION);
		StringBuilder text = new StringBuilder(rows.size() * 32);
		text.append(INDICATORS_HEADER).append('\n');
		for (GpwIndicatorRow row : rows) {
			text.append(row.time()).append(',')
					.append(value(row.marketValue(), "%.2f")).append(',')
					.append(value(row.priceToEarnings(), "%.4f")).append(',')
					.append(value(row.priceToBook(), "%.4f")).append('\n');
		}
		Files.writeString(file, text, StandardCharsets.US_ASCII);
		return file;
	}

	private static String value(double value, String format) {
		return Double.isNaN(value) || Double.isInfinite(value) ? "" : String.format(Locale.US, format, value);
	}

	private static void append(StringBuilder text, GpwQuoteRow row) {
		text.append(row.time()).append(',')
				.append(price(row.open())).append(',')
				.append(price(row.high())).append(',')
				.append(price(row.low())).append(',')
				.append(price(row.close())).append(',')
				.append(volume(row.volume()))
				.append('\n');
	}

	static String volume(double value) {
		if (!Double.isFinite(value)) {
			return "0";
		}
		if (Math.abs(value) >= WHOLE_VOLUME) {
			return Long.toString(Math.round(value));
		}
		return new BigDecimal(value).round(new MathContext(VOLUME_DIGITS)).stripTrailingZeros().toPlainString();
	}

	static String price(double value) {
		if (!Double.isFinite(value) || value == 0 || Math.abs(value) >= SMALL_PRICE) {
			return String.format(Locale.US, "%.4f", value);
		}
		BigDecimal rounded = BigDecimal.valueOf(value).round(new MathContext(PRICE_DIGITS, RoundingMode.HALF_UP));
		int scale = rounded.scale() + PRICE_DIGITS - rounded.precision();
		return rounded.setScale(Math.max(PRICE_DECIMALS, scale), RoundingMode.HALF_UP).toPlainString();
	}
}
