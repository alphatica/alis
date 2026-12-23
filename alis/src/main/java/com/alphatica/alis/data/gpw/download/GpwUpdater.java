package com.alphatica.alis.data.gpw.download;

import com.alphatica.alis.data.gpw.build.GpwDataBuilder;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;

public final class GpwUpdater {

	private static final Logger LOG = LogManager.getLogger(GpwUpdater.class);
	private static final String CACHE_PREFIX = "cache_update_";
	private static final String DAY_URL = "https://www.gpw.pl/archiwum-notowan?fetch=1&type=%s&instrument=&date=%s";
	private static final DateTimeFormatter URL_DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy");
	private static final long DELAY_MILLIS = 3000;
	private static final long JITTER_MILLIS = 1000;

	private final Path gpwDirectory;
	private final GpwRequester requester;
	private final GpwProgress progress;
	private final PrintStream out;
	private final LocalDate today;

	GpwUpdater(Path gpwDirectory, GpwRequester requester, GpwProgress progress, PrintStream out, LocalDate today) {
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
		new GpwUpdater(gpwDirectory, requester, progress, out, LocalDate.now()).run();
	}

	@SuppressWarnings("java:S106")
	public static void main(String[] args) throws IOException {
		Path gpwDirectory = args.length > 0 ? Path.of(args[0]) : GpwFullDownload.DEFAULT_DIRECTORY;
		try (GpwHttpTransport http = new GpwHttpTransport()) {
			run(gpwDirectory, http, (stage, done, total, secondsLeft) -> System.out.printf("[%s %d/%d%s]%n", stage, done, total,
					secondsLeft < 0 ? "" : String.format(" ~%d:%02d", secondsLeft / 60, secondsLeft % 60)), () -> false, System.out);
		} catch (GpwNotRespondingException e) {
			LOG.error("{}", e.getMessage(), e);
			System.out.println(e.getMessage() + ": " + e.getCause());
		} catch (IllegalStateException e) {
			LOG.error("{}", e.getMessage(), e);
			System.out.println(e.getMessage());
		}
	}

	void run() throws IOException {
		Path state = gpwDirectory.resolve(GpwFullDownload.STATE_FILE);
		if (!Files.exists(state)) {
			throw new IllegalStateException(state + " not found - download the data from scratch first");
		}
		int lastSession = GpwFullDownload.readState(state);
		LocalDate first = LocalDate.parse(Integer.toString(lastSession), DateTimeFormatter.BASIC_ISO_DATE).plusDays(1);
		List<LocalDate> days = weekdays(first, today);
		Path cacheDirectory = GpwFullDownload.cacheDirectory(gpwDirectory, CACHE_PREFIX, today);
		out.printf("Days to check: %d (%s..%s), cache %s%n", days.size(), first, today, cacheDirectory);
		GpwPageCache cache = new GpwPageCache(cacheDirectory);
		GpwNewConnectDownload newConnect = new GpwNewConnectDownload(requester, progress, out);
		if (!GpwNewConnectRaw.exists(gpwDirectory)) {
			newConnect.history(cache, GpwRawSessions.between(gpwDirectory.resolve("raw").resolve("stocks"), GpwNewConnectDay.FIRST_SESSION,
					lastSession), gpwDirectory);
		}
		List<LocalDate> sessions = downloadDays(cache, days, newConnect);
		if (!sessions.isEmpty()) {
			byte[] lastStocks = cache.read(GpwPageCache.dayKey(GpwInstrumentType.STOCK, sessions.getLast().toString()));
			new GpwUpdateTickers(gpwDirectory, requester, progress, out).update(GpwXlsDay.parse(lastStocks, GpwInstrumentType.STOCK));
			append(cache, sessions);
			appendNewConnect(cache, sessions, newConnect);
		}
		GpwStatistics statistics = new GpwStatistics(gpwDirectory, requester, progress, out, today);
		statistics.monthly(cache);
		if (sessions.isEmpty()) {
			out.println("No new sessions");
		} else {
			progress.report(GpwStage.DATA, 0, 1, -1);
			GpwDataBuilder.build(gpwDirectory, out, today);
			progress.report(GpwStage.DATA, 1, 1, -1);
			lastSession = Integer.parseInt(sessions.getLast().format(DateTimeFormatter.BASIC_ISO_DATE));
		}
		statistics.indicators(lastSession);
		GpwFullDownload.writeState(state, lastSession);
		GpwFullDownload.deleteRecursively(cacheDirectory);
		out.printf("Updated %d sessions up to %d, cache removed%n", sessions.size(), lastSession);
	}

	private List<LocalDate> downloadDays(GpwPageCache cache, List<LocalDate> days, GpwNewConnectDownload newConnect)
			throws IOException {
		List<LocalDate> sessions = new ArrayList<>();
		long started = requester.now();
		progress.report(GpwStage.SESSIONS, 0, days.size(), -1);
		for (int done = 0; done < days.size(); done++) {
			LocalDate day = days.get(done);
			if (GpwXlsDay.isXls(day(cache, GpwInstrumentType.STOCK, day))) {
				if (!GpwXlsDay.isXls(day(cache, GpwInstrumentType.INDEX, day))) {
					out.printf("Indices of %s not published yet, stopping before this day%n", day);
					LOG.warn("Indices of {} not published yet, stopping before this day", day);
					break;
				}
				if (!newConnect.available(cache, day)) {
					out.printf("NewConnect of %s not published yet, stopping before this day%n", day);
					LOG.warn("NewConnect of {} not published yet, stopping before this day", day);
					break;
				}
				sessions.add(day);
			}
			long elapsed = requester.now() - started;
			long left = Math.round(elapsed / (double) (done + 1) * (days.size() - done - 1) / 1000.0);
			progress.report(GpwStage.SESSIONS, done + 1, days.size(), left);
		}
		out.printf("Sessions found: %d of %d days%n", sessions.size(), days.size());
		return sessions;
	}

	private byte[] day(GpwPageCache cache, GpwInstrumentType type, LocalDate day) throws IOException {
		String key = GpwPageCache.dayKey(type, day.toString());
		if (cache.contains(key)) {
			byte[] cached = cache.read(key);
			if (GpwXlsDay.isXls(cached)) {
				return cached;
			}
		}
		byte[] body = requester.day(DAY_URL.formatted(type.getCode(), day.format(URL_DATE)));
		if (GpwXlsDay.isXls(body)) {
			cache.write(key, body);
		}
		return body;
	}

	private void append(GpwPageCache cache, List<LocalDate> sessions) throws IOException {
		for (GpwInstrumentType type : List.of(GpwInstrumentType.STOCK, GpwInstrumentType.INDEX)) {
			Map<String, List<List<String>>> byName = new LinkedHashMap<>();
			for (LocalDate session : sessions) {
				byte[] content = cache.read(GpwPageCache.dayKey(type, session.toString()));
				List<GpwXlsDay.Line> lines = GpwXlsDay.isXls(content) ? GpwXlsDay.parse(content, type) : List.of();
				lines.forEach(line -> byName.computeIfAbsent(line.name(), ignored -> new ArrayList<>()).add(line.cells()));
			}
			Path directory = gpwDirectory.resolve("raw").resolve(type == GpwInstrumentType.INDEX ? "indices" : "stocks");
			int added = 0;
			for (Map.Entry<String, List<List<String>>> entry : byName.entrySet()) {
				added += GpwRawFiles.append(directory, entry.getKey(), entry.getValue());
			}
			out.printf("%s: %d rows added to %d files%n", directory, added, byName.size());
		}
	}

	private void appendNewConnect(GpwPageCache cache, List<LocalDate> sessions, GpwNewConnectDownload newConnect) throws IOException {
		Path directory = GpwNewConnectRaw.directory(gpwDirectory);
		List<Integer> unreadable = new ArrayList<>();
		int added = newConnect.append(cache, sessions, directory, unreadable);
		if (!unreadable.isEmpty()) {
			GpwNewConnectRaw.addMissing(directory, unreadable);
		}
		out.printf("%s: %d rows added%n", directory, added);
	}

	static List<LocalDate> weekdays(LocalDate from, LocalDate to) {
		List<LocalDate> days = new ArrayList<>();
		for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
			if (day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY) {
				days.add(day);
			}
		}
		return days;
	}
}
