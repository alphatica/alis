package com.alphatica.alis.data.gpw.build;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

final class GpwCapitalizationFile {

	private static final Logger LOG = LogManager.getLogger(GpwCapitalizationFile.class);
	private static final double SHARES_PER_MILLION = 1_000_000;
	private static final double LOWEST_MEDIAN_PRICE = 0.001;
	private static final double RATIO_TOLERANCE = 0.01;

	private GpwCapitalizationFile() {
	}

	static List<GpwCapitalizationLine> read(Path file, YearMonth month, List<String> messages) throws IOException {
		List<String> text = Files.readAllLines(file, StandardCharsets.UTF_8);
		List<Row> rows = new ArrayList<>();
		for (int index = 1; index < text.size(); index++) {
			String[] cells = text.get(index).split(";", -1);
			try {
				rows.add(new Row(cells[1], cells[2], GpwCapitalizationLine.value(cells[3]), GpwCapitalizationLine.value(cells[4]), GpwCapitalizationLine.value(cells[7]),
						GpwCapitalizationLine.value(cells[8]), GpwCapitalizationLine.value(cells[9])));
			} catch (RuntimeException e) {
				LOG.warn("{} line {}: {}, skipped", file, index + 1, e.toString());
			}
		}
		double sharesDivisor = sharesInUnits(rows) ? SHARES_PER_MILLION : 1;
		boolean swapped = ratiosSwapped(rows);
		if (sharesDivisor != 1) {
			report(file, month, "number of shares given in units, divided by 1 000 000", messages);
		}
		if (swapped) {
			report(file, month, "C/Z and C/WK columns swapped", messages);
		}
		return rows.stream().map(row -> new GpwCapitalizationLine(month, row.isin(), row.name(), row.shares() / sharesDivisor, row.marketValue(),
				swapped ? row.second() : row.first(), swapped ? row.first() : row.second())).toList();
	}

	private static boolean sharesInUnits(List<Row> rows) {
		double[] prices = rows.stream().filter(row -> row.shares() > 0 && row.marketValue() > 0)
				.mapToDouble(row -> row.marketValue() / row.shares()).sorted().toArray();
		return prices.length > 0 && prices[prices.length / 2] < LOWEST_MEDIAN_PRICE;
	}

	private static boolean ratiosSwapped(List<Row> rows) {
		int first = 0;
		int second = 0;
		for (Row row : rows) {
			if (row.marketValue() > 0 && row.bookValue() > 0) {
				double priceToBook = row.marketValue() / row.bookValue();
				first += matches(row.first(), priceToBook) ? 1 : 0;
				second += matches(row.second(), priceToBook) ? 1 : 0;
			}
		}
		return first > second;
	}

	private static boolean matches(double ratio, double priceToBook) {
		return Math.abs(ratio - priceToBook) <= RATIO_TOLERANCE + RATIO_TOLERANCE * priceToBook;
	}

	private static void report(Path file, YearMonth month, String problem, List<String> messages) {
		LOG.warn("{}: {}", file, problem);
		messages.add("kap " + month + ": " + problem);
	}

	private record Row(String isin, String name, double shares, double marketValue, double bookValue, double first, double second) {
	}
}
