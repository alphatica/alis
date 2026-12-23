package com.alphatica.alis.data.gpw.download;

import com.alphatica.alis.data.gpw.build.GpwDataBuilder;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

public final class GpwFullDownload {

	private static final Logger LOG = LogManager.getLogger(GpwFullDownload.class);
	static final Path DEFAULT_DIRECTORY = Path.of(System.getProperty("user.home"), "Alphatica", "gpw");
	public static final String STATE_FILE = "state.csv";
	static final String STATE_HEADER = "last_session";

	static final String CACHE_PREFIX = "cache_full_";
	private static final DateTimeFormatter CACHE_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
	private static final String HISTORY_URL = "https://www.gpw.pl/archiwum-notowan-full?type=%s&date=&instrument=%s";
	private static final long DELAY_MILLIS = 3000;
	private static final long JITTER_MILLIS = 1000;
	private static final List<GpwInstrumentType> TYPES = List.of(GpwInstrumentType.STOCK, GpwInstrumentType.INDEX);

	private final Path gpwDirectory;
	private final GpwRequester requester;
	private final GpwProgress progress;
	private final PrintStream out;
	private final LocalDate today;

	GpwFullDownload(Path gpwDirectory, GpwRequester requester, GpwProgress progress, PrintStream out, LocalDate today) {
		this.gpwDirectory = gpwDirectory;
		this.requester = requester;
		this.progress = progress;
		this.out = out;
		this.today = today;
	}

	public static void run(Path gpwDirectory, GpwHttp http, GpwProgress progress, BooleanSupplier cancelled, PrintStream out)
			throws IOException {
		GpwRequester requester = new GpwRequester(http, DELAY_MILLIS,
				() -> ThreadLocalRandom.current().nextLong(JITTER_MILLIS + 1), System::currentTimeMillis, Thread::sleep, cancelled,
				out, progress::file);
		new GpwFullDownload(gpwDirectory, requester, progress, out, LocalDate.now()).run();
	}

	public static void main(String[] args) throws IOException {
		Path gpwDirectory = args.length > 0 ? Path.of(args[0]) : DEFAULT_DIRECTORY;
		try (GpwHttpTransport http = new GpwHttpTransport()) {
			run(gpwDirectory, http, GpwFullDownload::print, () -> false, System.out);
		} catch (GpwNotRespondingException e) {
			LOG.error("{}", e.getMessage(), e);
			System.out.println(e.getMessage() + ": " + e.getCause());
		} catch (IllegalStateException e) {
			LOG.error("{}", e.getMessage(), e);
			System.out.println(e.getMessage());
		}
	}

	void run() throws IOException {
		Path state = gpwDirectory.resolve(STATE_FILE);
		if (Files.exists(state)) {
			throw new IllegalStateException(state + " exists, the data is already downloaded - use update");
		}
		Path cacheDirectory = cacheDirectory();
		out.println("Page cache: " + cacheDirectory);
		GpwPageCache cache = new GpwPageCache(cacheDirectory);
		downloadPages(cache, instruments(cache));
		deleteRecursively(gpwDirectory.resolve("raw"));
		GpwRawBuilder.build(cacheDirectory, gpwDirectory, progress, out);
		Path rawStocks = gpwDirectory.resolve("raw").resolve("stocks");
		int lastSession = GpwRawSessions.lastBefore(rawStocks, startOf(cacheDirectory));
		new GpwNewConnectDownload(requester, progress, out).history(cache,
				GpwRawSessions.between(rawStocks, GpwNewConnectDay.FIRST_SESSION, lastSession), gpwDirectory);
		downloadTickers();
		GpwStatistics statistics = new GpwStatistics(gpwDirectory, requester, progress, out, today);
		statistics.monthly(cache);
		progress.report(GpwStage.DATA, 0, 1, -1);
		GpwDataBuilder.build(gpwDirectory, out, today);
		progress.report(GpwStage.DATA, 1, 1, -1);
		statistics.indicators(lastSession());
		writeState(state, lastSession);
		deleteRecursively(cacheDirectory);
		out.println("Done, page cache removed");
	}

	private List<Page> instruments(GpwPageCache cache) throws IOException {
		List<Page> pages = new ArrayList<>();
		long started = requester.now();
		for (int index = 0; index < TYPES.size(); index++) {
			GpwInstrumentType type = TYPES.get(index);
			progress.report(GpwStage.INSTRUMENTS, index, TYPES.size(), -1);
			String key = GpwPageCache.instrumentListKey(type);
			if (!cache.contains(key)) {
				byte[] list = requester.list(GpwInstrumentListLoader.URL, GpwInstrumentListLoader.FORM.formatted(type.getCode()));
				cache.write(key, GpwInstrumentListLoader.join(GpwInstrumentListLoader.parse(list)));
			}
			List<GpwInstrumentName> names = GpwInstrumentListLoader.split(cache.read(key));
			out.printf("%s: %d instruments%n", type.getLabel(), names.size());
			names.forEach(name -> pages.add(new Page(type, name)));
		}
		progress.report(GpwStage.INSTRUMENTS, TYPES.size(), TYPES.size(), secondsLeft(started, TYPES.size(), 0));
		return pages;
	}

	private void downloadPages(GpwPageCache cache, List<Page> pages) throws IOException {
		List<Page> missing = new ArrayList<>();
		for (Page page : pages) {
			if (!cache.contains(GpwPageCache.instrumentKey(page.type(), page.name()))) {
				missing.add(page);
			}
		}
		out.printf("Pages: %d instruments, %d already in the cache, %d to download%n", pages.size(), pages.size() - missing.size(),
				missing.size());
		long started = requester.now();
		progress.report(GpwStage.PAGES, 0, missing.size(), -1);
		for (int done = 0; done < missing.size(); done++) {
			Page page = missing.get(done);
			byte[] content = requester.page(HISTORY_URL.formatted(page.type().getCode(), page.name().encoded()));
			cache.write(GpwPageCache.instrumentKey(page.type(), page.name()), content);
			progress.report(GpwStage.PAGES, done + 1, missing.size(), secondsLeft(started, done + 1, missing.size() - done - 1));
		}
	}

	private void downloadTickers() throws IOException {
		long started = requester.now();
		int[] total = {0};
		GpwTickerListBuilder.build(gpwDirectory, isin -> GpwTickerListBuilder.card(requester, isin), out, true,
				(done, all) -> {
					total[0] = all;
					progress.report(GpwStage.TICKERS, done, all, done == 0 ? -1 : secondsLeft(started, done, all - done));
				});
		progress.report(GpwStage.TICKERS, total[0], total[0], 0);
	}

	private long secondsLeft(long started, int done, int remaining) {
		if (done == 0) {
			return -1;
		}
		long elapsed = requester.now() - started;
		return Math.round(elapsed / (double) done * remaining / 1000.0);
	}

	private Path cacheDirectory() throws IOException {
		return cacheDirectory(gpwDirectory, CACHE_PREFIX, today);
	}

	static Path cacheDirectory(Path gpwDirectory, String prefix, LocalDate today) throws IOException {
		if (Files.isDirectory(gpwDirectory)) {
			try (Stream<Path> directories = Files.list(gpwDirectory)) {
				Path newest = directories.filter(Files::isDirectory)
						.filter(path -> path.getFileName().toString().startsWith(prefix))
						.max(Comparator.comparing(path -> path.getFileName().toString()))
						.orElse(null);
				if (newest != null) {
					return newest;
				}
			}
		}
		return gpwDirectory.resolve(prefix + today.format(CACHE_DATE));
	}

	private LocalDate startOf(Path cacheDirectory) {
		String name = cacheDirectory.getFileName().toString();
		try {
			return LocalDate.parse(name.substring(CACHE_PREFIX.length()), CACHE_DATE);
		} catch (RuntimeException e) {
			LOG.warn("No date in cache directory name {}, using {}", name, today);
			return today;
		}
	}

	private int lastSession() throws IOException {
		List<String> lines = Files.readAllLines(gpwDirectory.resolve(GpwDataBuilder.DATA_DIRECTORY)
				.resolve(GpwDataBuilder.INSTRUMENTS_FILE), StandardCharsets.UTF_8);
		return lines.stream().skip(1).mapToInt(line -> Integer.parseInt(line.split(",")[5])).max()
				.orElseThrow(() -> new IOException("No instruments in " + GpwDataBuilder.INSTRUMENTS_FILE));
	}

	static void writeState(Path state, int lastSession) throws IOException {
		Path temp = state.resolveSibling(STATE_FILE + ".tmp");
		Files.writeString(temp, STATE_HEADER + "\n" + lastSession + "\n", StandardCharsets.UTF_8);
		Files.move(temp, state, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	static int readState(Path state) throws IOException {
		List<String> lines = Files.readAllLines(state, StandardCharsets.UTF_8);
		if (lines.size() < 2 || !STATE_HEADER.equals(lines.getFirst())) {
			throw new IOException("Unexpected content of " + state);
		}
		return Integer.parseInt(lines.get(1).strip());
	}

	public static void deleteRecursively(Path directory) throws IOException {
		if (!Files.exists(directory)) {
			return;
		}
		try (Stream<Path> paths = Files.walk(directory)) {
			for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
				Files.delete(path);
			}
		}
	}

	@SuppressWarnings("java:S106")
	private static void print(GpwStage stage, int done, int total, long secondsLeft) {
		String eta = secondsLeft < 0 ? "" : String.format(" ~%d:%02d", secondsLeft / 60, secondsLeft % 60);
		System.out.printf("[%s %d/%d%s]%n", stage, done, total, eta);
	}

	private record Page(GpwInstrumentType type, GpwInstrumentName name) {
	}
}
