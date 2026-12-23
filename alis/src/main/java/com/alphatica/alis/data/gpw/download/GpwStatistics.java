package com.alphatica.alis.data.gpw.download;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class GpwStatistics {

	private static final Logger LOG = LogManager.getLogger(GpwStatistics.class);
	static final YearMonth FIRST_MONTH = YearMonth.of(2005, 1);
	static final YearMonth FIRST_XLS = YearMonth.of(2014, 1);
	static final String MONTHLY_URL = "https://www.gpw.pl/pub/GPW/statystyki/statystyki_miesieczne/%s_GPW.%s";
	static final String INDICATORS_URL = "https://www.gpw.pl/wskazniki";
	private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");
	private static final String NOT_FOUND_TITLE = "- 404</title>";

	private final Path gpwDirectory;
	private final GpwRequester requester;
	private final GpwProgress progress;
	private final PrintStream out;
	private final LocalDate today;

	GpwStatistics(Path gpwDirectory, GpwRequester requester, GpwProgress progress, PrintStream out, LocalDate today) {
		this.gpwDirectory = gpwDirectory;
		this.requester = requester;
		this.progress = progress;
		this.out = out;
		this.today = today;
	}

	static List<YearMonth> missingMonths(Path gpwDirectory, LocalDate today) {
		Path kap = gpwDirectory.resolve("raw").resolve(GpwRawFiles.KAP_DIRECTORY);
		List<YearMonth> months = new ArrayList<>();
		for (YearMonth month = FIRST_MONTH; month.isBefore(YearMonth.from(today)); month = month.plusMonths(1)) {
			if (!Files.exists(kap.resolve(month.format(MONTH) + GpwRawFiles.EXTENSION))) {
				months.add(month);
			}
		}
		return months;
	}

	static boolean isNotPublished(byte[] body) {
		return !GpwXlsDay.isXls(body) && GpwRequester.isComplete(body)
				&& new String(body, StandardCharsets.UTF_8).contains(NOT_FOUND_TITLE);
	}

	void monthly(GpwPageCache cache) throws IOException {
		List<YearMonth> months = missingMonths(gpwDirectory, today);
		out.printf("Monthly statistics: %d months missing%n", months.size());
		Path directory = gpwDirectory.resolve("raw").resolve(GpwRawFiles.KAP_DIRECTORY);
		long started = requester.now();
		progress.report(GpwStage.MONTHLY, 0, months.size(), -1);
		int saved = 0;
		for (int done = 0; done < months.size(); done++) {
			if (save(cache, months.get(done), directory)) {
				saved++;
			}
			long elapsed = requester.now() - started;
			progress.report(GpwStage.MONTHLY, done + 1, months.size(),
					Math.round(elapsed / (double) (done + 1) * (months.size() - done - 1) / 1000.0));
		}
		out.printf("Monthly statistics: %d months saved in %s%n", saved, directory);
	}

	private boolean save(GpwPageCache cache, YearMonth yearMonth, Path directory) throws IOException {
		String month = yearMonth.format(MONTH);
		String extension = yearMonth.isBefore(FIRST_XLS) ? "pdf" : "xls";
		String key = "monthly/" + month + "." + extension;
		if (!cache.contains(key)) {
			cache.write(key, requester.monthly(MONTHLY_URL.formatted(month, extension)));
		}
		byte[] file = cache.read(key);
		if (isNotPublished(file)) {
			out.println(month + ": not published");
			LOG.warn("Monthly statistics {}: not published", month);
			return false;
		}
		List<List<String>> rows;
		try {
			rows = yearMonth.isBefore(FIRST_XLS) ? GpwCapitalizationPdf.parse(file) : GpwCapitalizationSheet.parse(file);
		} catch (IOException e) {
			out.println(month + ": " + extension.toUpperCase(Locale.ROOT) + " not read (" + e.getMessage() + ")");
			LOG.warn("Monthly statistics {}: {} not read", month, extension, e);
			return false;
		}
		write(directory, month, GpwRawFiles.KAP_HEADER, rows);
		return true;
	}

	void indicators(int lastSession) throws IOException {
		progress.report(GpwStage.INDICATORS, 0, 1, -1);
		GpwIndicatorsPage.Table table = GpwIndicatorsPage.parse(requester.page(INDICATORS_URL));
		Path file = write(gpwDirectory.resolve("raw").resolve(GpwRawFiles.INDICATORS_DIRECTORY), Integer.toString(lastSession),
				String.join(";", table.header()), table.rows());
		out.printf("Indicators: %d companies saved in %s%n", table.rows().size(), file);
		progress.report(GpwStage.INDICATORS, 1, 1, 0);
	}

	private static Path write(Path directory, String name, String header, List<List<String>> rows) throws IOException {
		StringBuilder text = new StringBuilder(header).append('\n');
		for (List<String> row : rows) {
			text.append(String.join(";", row)).append('\n');
		}
		return GpwRawFiles.replace(directory, name, text);
	}
}
