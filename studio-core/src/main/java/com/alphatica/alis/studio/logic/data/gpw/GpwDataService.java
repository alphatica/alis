package com.alphatica.alis.studio.logic.data.gpw;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.alphatica.alis.data.gpw.build.GpwDataBuilder;
import com.alphatica.alis.data.gpw.download.GpwFullDownload;
import com.alphatica.alis.data.gpw.download.GpwHttpTransport;
import com.alphatica.alis.data.gpw.download.GpwProgress;
import com.alphatica.alis.data.gpw.download.GpwRawFiles;
import com.alphatica.alis.data.gpw.download.GpwStatus;
import com.alphatica.alis.data.gpw.download.GpwUpdater;
import com.alphatica.alis.data.gpw.load.BuiltInDelistings;
import com.alphatica.alis.data.gpw.load.GpwEvent;
import com.alphatica.alis.data.gpw.load.GpwEvents;
import com.alphatica.alis.data.gpw.load.GpwLoadResult;
import com.alphatica.alis.data.gpw.load.GpwTransaction;
import com.alphatica.alis.studio.dao.AccountActionCSVFacade;
import com.alphatica.alis.studio.logic.trading.account.AccountProvider;
import com.alphatica.alis.trading.account.actions.AccountAction;
import com.alphatica.alis.trading.account.actions.Trade;
import com.alphatica.alis.trading.order.Direction;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

public final class GpwDataService {

	private static final Logger LOG = LogManager.getLogger(GpwDataService.class);
	public static final String UNKNOWN_DIRECTORY = "Not GPW data. Expected raw/stocks/*.csv starting with '" + GpwRawFiles.HEADER
			+ "' or data/stocks/*.csv starting with '" + GpwDataService.PREPARED_HEADER + "'";
	public static final String FULL_DOWNLOAD_NOT_CONFIRMED = "Full download needs confirmation";
	public static final String NEWCONNECT_DOWNLOAD_NOT_CONFIRMED = "NewConnect history download needs confirmation";
	private static final String PREPARED_HEADER = "time,open,high,low,close,volume";
	private static final String DATA = "data";
	private static final String RAW = "raw";

	private GpwDataService() {
	}

	public record Loaded(GpwLoadResult result, List<GpwEvent> events) {
	}

	public static void download(Path gpwDirectory, boolean full, GpwProgress progress, BooleanSupplier cancelled, PrintStream out)
			throws IOException {
		GpwStatus status = GpwStatus.read(gpwDirectory, LocalDate.now());
		notConfirmed(status, full).ifPresent(message -> {
			throw new IllegalStateException(message);
		});
		BuiltInDelistings.addMissing(gpwDirectory, out);
		try (GpwHttpTransport http = new GpwHttpTransport(cancelled)) {
			if (status.state() == GpwStatus.State.READY) {
				GpwUpdater.run(gpwDirectory, http, progress, cancelled, out);
			} else {
				GpwFullDownload.run(gpwDirectory, http, progress, cancelled, out);
			}
		}
	}

	public static Optional<String> notConfirmed(GpwStatus status, boolean confirmed) {
		if (confirmed) {
			return Optional.empty();
		}
		if (status.state() != GpwStatus.State.READY) {
			return Optional.of(FULL_DOWNLOAD_NOT_CONFIRMED);
		}
		return status.newConnectMissing() ? Optional.of(NEWCONNECT_DOWNLOAD_NOT_CONFIRMED) : Optional.empty();
	}

	public static Loaded load(Path gpwDirectory, PrintStream out) throws IOException {
		GpwLoadResult result = GpwDataProvider.load(gpwDirectory);
		return new Loaded(result, events(gpwDirectory, result, out));
	}

	public static Loaded loadDirectory(Path directory, PrintStream out) throws IOException {
		Layout layout = Layout.of(directory.toAbsolutePath().normalize());
		boolean prepared = layout.prepared() && (!layout.raw() || isCurrent(layout.root(), layout.dataDirectory()));
		if (prepared) {
			out.println("Loading prepared data from " + layout.dataDirectory());
			GpwLoadResult result = GpwDataProvider.load(layout.dataDirectory());
			return new Loaded(result, events(layout.dataDirectory(), result, out));
		}
		if (layout.raw()) {
			out.println("Building data from " + layout.rawDirectory());
			return fromRaw(layout.root(), layout.rawDirectory(), out);
		}
		throw new IllegalArgumentException(UNKNOWN_DIRECTORY);
	}

	public static List<GpwTransaction> transactions(PrintStream out) {
		List<GpwTransaction> transactions = new ArrayList<>();
		try {
			for (AccountActionCSVFacade.Row row : AccountProvider.getAccountRows()) {
				AccountAction action = row.action();
				if (action.actionType() instanceof Trade trade) {
					transactions.add(new GpwTransaction(trade.marketName().toString(), action.time(),
							trade.direction() == Direction.BUY, trade.price(), trade.quantity(), row.text()));
				}
			}
		} catch (IOException e) {
			out.println("Account not read, events without positions: " + e.getMessage());
			LOG.warn("Account not read, events without positions", e);
		}
		return transactions;
	}

	private static Loaded fromRaw(Path root, Path raw, PrintStream out) throws IOException {
		Path temporary = Files.createTempDirectory("alis-gpw-");
		try {
			Files.createSymbolicLink(temporary.resolve(RAW), raw);
			for (String file : List.of("tickers.csv", "delisted.csv")) {
				if (Files.isRegularFile(root.resolve(file))) {
					Files.copy(root.resolve(file), temporary.resolve(file));
				}
			}
			GpwDataBuilder.build(temporary, out, LocalDate.now());
			return load(temporary, out);
		} finally {
			deleteRecursively(temporary);
		}
	}

	private static List<GpwEvent> events(Path directory, GpwLoadResult result, PrintStream out) throws IOException {
		return GpwEvents.collect(directory, result.data(), result.problems(), transactions(out));
	}

	private static boolean isCurrent(Path root, Path data) throws IOException {
		Path state = root.resolve(GpwFullDownload.STATE_FILE);
		Path instruments = data.resolve(GpwDataBuilder.INSTRUMENTS_FILE);
		if (!Files.isRegularFile(state) || !Files.isRegularFile(instruments)) {
			return false;
		}
		List<String> stateLines = Files.readAllLines(state, StandardCharsets.UTF_8);
		Optional<Integer> last = Files.readAllLines(instruments, StandardCharsets.UTF_8).stream().skip(1)
				.map(line -> line.split(",")).filter(fields -> fields.length > 5).map(fields -> Integer.parseInt(fields[5]))
				.max(Integer::compare);
		return stateLines.size() > 1 && last.isPresent() && last.get() == Integer.parseInt(stateLines.get(1).strip());
	}

	private static boolean startsWith(Path directory, String header) throws IOException {
		if (!Files.isDirectory(directory)) {
			return false;
		}
		try (Stream<Path> files = Files.list(directory)) {
			Optional<Path> first = files.filter(path -> path.toString().endsWith(".csv")).sorted().findFirst();
			if (first.isEmpty()) {
				return false;
			}
			try (Stream<String> lines = Files.lines(first.get(), StandardCharsets.UTF_8)) {
				return lines.findFirst().map(header::equals).orElse(false);
			}
		}
	}

	private record Layout(Path root, Path dataDirectory, Path rawDirectory, boolean prepared, boolean raw) {
		static Layout of(Path directory) throws IOException {
			String name = directory.getFileName() == null ? "" : directory.getFileName().toString();
			boolean isData = DATA.equals(name);
			boolean isRaw = RAW.equals(name);
			Path root = (isData || isRaw) && directory.getParent() != null ? directory.getParent() : directory;
			Path data = isData ? directory : root.resolve(DATA);
			Path raw = isRaw ? directory : root.resolve(RAW);
			return new Layout(root, data, raw, !isRaw && startsWith(data.resolve("stocks"), PREPARED_HEADER),
					!isData && startsWith(raw.resolve("stocks"), GpwRawFiles.HEADER));
		}
	}

	private static void deleteRecursively(Path directory) throws IOException {
		try (Stream<Path> paths = Files.walk(directory)) {
			for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
				Files.delete(path);
			}
		}
	}
}
