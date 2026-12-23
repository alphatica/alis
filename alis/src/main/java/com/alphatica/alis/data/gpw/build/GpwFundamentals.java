package com.alphatica.alis.data.gpw.build;

import com.alphatica.alis.data.gpw.download.GpwNewConnectRaw;
import com.alphatica.alis.data.gpw.download.GpwRawFiles;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

final class GpwFundamentals {

	private static final Logger LOG = LogManager.getLogger(GpwFundamentals.class);
	private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyyMM");
	private static final double SHARES_PER_MILLION = 1_000_000;
	private static final List<String> INDICATOR_COLUMNS = List.of("Kod", "Liczba wyemitowanych akcji", "Wartość rynkowa (mln zł)",
			"C/Z", "C/WK");

	private final Map<String, NavigableMap<Integer, GpwFundamental>> byIsin = new HashMap<>();

	static GpwFundamentals read(Path raw, List<GpwIsinSeries> stocks, List<String> messages) throws IOException {
		GpwFundamentals fundamentals = new GpwFundamentals();
		GpwMonthCloses closes = new GpwMonthCloses(stocks);
		List<GpwCapitalizationLine> lines = kapLines(raw.resolve(GpwRawFiles.KAP_DIRECTORY), messages);
		Map<GpwCapitalizationLine, String> isins = new GpwCapitalizationMapping(closes).map(lines, messages);
		isins.forEach((line, isin) -> {
			Integer asOf = closes.lastSession(line.month());
			if (asOf != null) {
				fundamentals.add(isin, new GpwFundamental(asOf, line.shares(), line.marketValue(), line.priceToEarnings(),
						line.priceToBook()));
			}
		});
		fundamentals.readIndicators(raw.resolve(GpwRawFiles.INDICATORS_DIRECTORY), isin -> true);
		fundamentals.readIndicators(raw.resolve(GpwNewConnectRaw.DIRECTORY).resolve(GpwNewConnectRaw.INDICATORS),
				stocks.stream().map(GpwIsinSeries::isin).collect(Collectors.toUnmodifiableSet())::contains);
		messages.add("fundamentals: " + lines.size() + " kap rows, " + isins.size() + " with ISIN, " + fundamentals.byIsin.size()
				+ " ISINs");
		return fundamentals;
	}

	Optional<GpwFundamental> at(String isin, int time) {
		return entry(isin, map -> map.floorEntry(time));
	}

	Optional<GpwFundamental> before(String isin, int time) {
		return entry(isin, map -> map.lowerEntry(time));
	}

	Optional<GpwFundamental> from(String isin, int time) {
		return entry(isin, map -> map.ceilingEntry(time));
	}

	private Optional<GpwFundamental> entry(String isin,
										   java.util.function.Function<NavigableMap<Integer, GpwFundamental>, Map.Entry<Integer, GpwFundamental>> find) {
		NavigableMap<Integer, GpwFundamental> values = byIsin.get(isin);
		return Optional.ofNullable(values == null ? null : find.apply(values)).map(Map.Entry::getValue);
	}

	private void add(String isin, GpwFundamental fundamental) {
		GpwFundamental previous = byIsin.computeIfAbsent(isin, ignored -> new TreeMap<>()).putIfAbsent(fundamental.asOf(), fundamental);
		if (previous != null && previous != fundamental) {
			LOG.warn("Fundamentals {} {}: second row ignored", isin, fundamental.asOf());
		}
	}

	private static List<GpwCapitalizationLine> kapLines(Path directory, List<String> messages) throws IOException {
		List<MonthLines> months = GpwParallel.map(files(directory), file -> {
			String name = file.getFileName().toString();
			YearMonth month = YearMonth.parse(name.substring(0, name.length() - GpwRawFiles.EXTENSION.length()), MONTH);
			List<String> fileMessages = new ArrayList<>();
			return new MonthLines(GpwCapitalizationFile.read(file, month, fileMessages), fileMessages);
		});
		List<GpwCapitalizationLine> lines = new ArrayList<>();
		for (MonthLines month : months) {
			lines.addAll(month.lines());
			messages.addAll(month.messages());
		}
		return lines;
	}

	private record MonthLines(List<GpwCapitalizationLine> lines, List<String> messages) {
	}

	private void readIndicators(Path directory, Predicate<String> keep) throws IOException {
		for (List<IsinFundamental> entries : GpwParallel.map(files(directory), file -> indicators(file, keep))) {
			entries.forEach(entry -> byIsin.computeIfAbsent(entry.isin(), ignored -> new TreeMap<>()).put(entry.fundamental().asOf(),
					entry.fundamental()));
		}
	}

	private static List<IsinFundamental> indicators(Path file, Predicate<String> keep) throws IOException {
		String name = file.getFileName().toString();
		int asOf = Integer.parseInt(name.substring(0, name.length() - GpwRawFiles.EXTENSION.length()));
		List<String> text = Files.readAllLines(file, StandardCharsets.UTF_8);
		List<String> header = text.isEmpty() ? List.of() : List.of(text.getFirst().split(";", -1));
		if (!header.containsAll(INDICATOR_COLUMNS)) {
			LOG.warn("{}: unexpected header, skipped", file);
			return List.of();
		}
		int[] columns = INDICATOR_COLUMNS.stream().mapToInt(header::indexOf).toArray();
		List<IsinFundamental> result = new ArrayList<>();
		for (int index = 1; index < text.size(); index++) {
			String[] cells = text.get(index).split(";", -1);
			try {
				if (keep.test(cells[columns[0]])) {
					double shares = GpwCapitalizationLine.value(cells[columns[1]]) / SHARES_PER_MILLION;
					result.add(new IsinFundamental(cells[columns[0]], new GpwFundamental(asOf, shares,
							GpwCapitalizationLine.value(cells[columns[2]]), GpwCapitalizationLine.value(cells[columns[3]]),
							GpwCapitalizationLine.value(cells[columns[4]]))));
				}
			} catch (RuntimeException e) {
				LOG.warn("{} line {}: {}, skipped", file, index + 1, e.toString());
			}
		}
		return result;
	}

	private record IsinFundamental(String isin, GpwFundamental fundamental) {
	}

	private static List<Path> files(Path directory) throws IOException {
		if (!Files.isDirectory(directory)) {
			return List.of();
		}
		try (Stream<Path> files = Files.list(directory)) {
			return files.filter(path -> path.toString().endsWith(GpwRawFiles.EXTENSION)).sorted().toList();
		}
	}
}
