package com.alphatica.alis.data.gpw.build;

import com.alphatica.alis.data.gpw.load.GpwEvent;
import com.alphatica.alis.data.gpw.load.GpwEvent.Kind;
import com.alphatica.alis.data.gpw.load.GpwEvent.Severity;
import com.alphatica.alis.data.time.Time;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class GpwDataCatalog {

	private static final String INSTRUMENTS_HEADER = "type,ticker,segment,isin,from,to,names";
	private static final String ADJUSTMENTS_HEADER = "ticker,segment,isin,date,factor,volume_factor,type,dividend,source,detected";

	private static final int DETECTED = 9;

	private final List<Instrument> instruments = new ArrayList<>();
	private final List<Adjustment> adjustments = new ArrayList<>();
	private final List<GpwEvent> pending = new ArrayList<>();

	void addInstrument(String type, String ticker, int segment, GpwIsinSeries isin) {
		instruments.add(new Instrument(type, ticker, segment, isin));
	}

	void addAdjustment(String ticker, int segment, GpwPriceEvent event, GpwEventType type) {
		adjustments.add(new Adjustment(ticker, segment, event, type));
	}

	void addPending(String ticker, GpwAdjustmentReport.Pending adjustment) {
		pending.add(new GpwEvent(Severity.WARNING, Kind.ADJUSTMENT_PENDING, ticker, new Time(adjustment.time()), null,
				String.format(Locale.US, "Factor %.4f for %s not applied yet: %d sessions around, needs %d", adjustment.factor(),
						adjustment.isin(), adjustment.sessions(), GpwPriceAdjuster.MIN_CHECKED),
				"Nothing to change: Update & Load applies this adjustment once " + GpwPriceAdjuster.MIN_CHECKED + " sessions around "
						+ adjustment.time() + " are available (now " + adjustment.sessions() + "). Until then prices before "
						+ adjustment.time() + " are not adjusted for it.", false));
	}

	void addAll(GpwDataCatalog other) {
		instruments.addAll(other.instruments);
		adjustments.addAll(other.adjustments);
		pending.addAll(other.pending);
	}

	List<GpwEvent> pending() {
		return List.copyOf(pending);
	}

	int adjustmentCount() {
		return adjustments.size();
	}

	void writeInstruments(Path file) throws IOException {
		StringBuilder text = new StringBuilder(INSTRUMENTS_HEADER).append('\n');
		instruments.stream()
				.sorted(Comparator.comparing(Instrument::type).thenComparing(Instrument::ticker)
						.thenComparingInt(instrument -> instrument.isin().first()))
				.forEach(instrument -> text.append(instrument.line()).append('\n'));
		Files.writeString(file, text, StandardCharsets.UTF_8);
	}

	void writeAdjustments(Path file, Path previous, LocalDate today) throws IOException {
		Map<String, String> detected = previouslyDetected(previous);
		StringBuilder text = new StringBuilder(ADJUSTMENTS_HEADER).append('\n');
		adjustments.stream()
				.sorted(Comparator.comparing(Adjustment::ticker).thenComparingInt(adjustment -> adjustment.event().time()))
				.forEach(adjustment -> text.append(adjustment.line()).append(',')
						.append(detected.getOrDefault(adjustment.key(), today.format(DateTimeFormatter.BASIC_ISO_DATE))).append('\n'));
		Path temp = file.resolveSibling(file.getFileName() + ".tmp");
		Files.writeString(temp, text, StandardCharsets.UTF_8);
		Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	private static Map<String, String> previouslyDetected(Path file) throws IOException {
		Map<String, String> detected = new HashMap<>();
		if (!Files.isRegularFile(file)) {
			return detected;
		}
		List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
		if (lines.isEmpty() || !ADJUSTMENTS_HEADER.equals(lines.getFirst())) {
			return detected;
		}
		for (String line : lines.subList(1, lines.size())) {
			String[] fields = line.split(",", -1);
			if (fields.length == DETECTED + 1) {
				detected.put(key(fields[0], fields[2], fields[3]), fields[DETECTED]);
			}
		}
		return detected;
	}

	private static String key(String ticker, String isin, String date) {
		return ticker + "," + isin + "," + date;
	}

	private record Instrument(String type, String ticker, int segment, GpwIsinSeries isin) {
		String line() {
			return String.join(",", type, ticker, Integer.toString(segment), isin.isin(), Integer.toString(isin.first()),
					Integer.toString(isin.last()), String.join("|", isin.names()));
		}
	}

	private record Adjustment(String ticker, int segment, GpwPriceEvent event, GpwEventType type) {
		String key() {
			return GpwDataCatalog.key(ticker, event.isin(), Integer.toString(event.time()));
		}

		String line() {
			double factor = event.factor();
			String dividend = type.isDividend()
					? String.format(Locale.US, "%.4f", event.previousClose() - event.reference())
					: "";
			return String.join(",", ticker, Integer.toString(segment), event.isin(), Integer.toString(event.time()),
					String.format(Locale.US, "%.6f", factor), String.format(Locale.US, "%.6f", 1.0 / factor), type.type().name(), dividend,
					type.source().name());
		}
	}
}
