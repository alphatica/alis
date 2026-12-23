package com.alphatica.alis.data.gpw.download;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

final class GpwNewConnectDownload {

	static final String URL = "https://newconnect.pl/pub/NEWCONNECT/statystyki/statystyki_dzienne/NC_%s.%s";
	private static final Logger LOG = LogManager.getLogger(GpwNewConnectDownload.class);
	private static final String XLS = "xls";
	private static final String XLSX = "xlsx";
	private static final String CACHE_KEY = "newconnect/day/";

	private final GpwRequester requester;
	private final GpwProgress progress;
	private final PrintStream out;
	private String extension = XLS;

	GpwNewConnectDownload(GpwRequester requester, GpwProgress progress, PrintStream out) {
		this.requester = requester;
		this.progress = progress;
		this.out = out;
	}

	static String key(LocalDate day) {
		return CACHE_KEY + day;
	}

	void history(GpwPageCache cache, List<LocalDate> sessions, Path gpwDirectory) throws IOException {
		out.printf("NewConnect: %d sessions to check%s%n", sessions.size(),
				sessions.isEmpty() ? "" : " (" + sessions.getFirst() + ".." + sessions.getLast() + ")");
		List<LocalDate> present = new ArrayList<>();
		List<Integer> missing = new ArrayList<>();
		long started = requester.now();
		progress.report(GpwStage.NEWCONNECT, 0, sessions.size(), -1);
		for (int done = 0; done < sessions.size(); done++) {
			LocalDate session = sessions.get(done);
			if (day(cache, session) == null) {
				missing.add(time(session));
				out.printf("NewConnect: no file for %s%n", session);
				LOG.warn("NewConnect: no file for {}", session);
			} else {
				present.add(session);
			}
			long elapsed = requester.now() - started;
			progress.report(GpwStage.NEWCONNECT, done + 1, sessions.size(),
					Math.round(elapsed / (double) (done + 1) * (sessions.size() - done - 1) / 1000.0));
		}
		Path temp = GpwNewConnectRaw.tempDirectory(gpwDirectory);
		GpwFullDownload.deleteRecursively(temp);
		int withoutFile = missing.size();
		int rows = append(cache, present, temp, missing);
		GpwNewConnectRaw.addMissing(temp, missing);
		GpwNewConnectRaw.publish(gpwDirectory);
		out.printf("NewConnect: %d rows from %d sessions in %s, %d sessions without a readable file%n", rows,
				present.size() - (missing.size() - withoutFile), GpwNewConnectRaw.directory(gpwDirectory), missing.size());
	}

	boolean available(GpwPageCache cache, LocalDate session) throws IOException {
		byte[] file = day(cache, session);
		if (file == null) {
			return false;
		}
		try {
			GpwNewConnectDay.parse(file, session);
			return true;
		} catch (IOException e) {
			LOG.warn("NewConnect file of {} not readable", session, e);
			return false;
		}
	}

	int append(GpwPageCache cache, List<LocalDate> sessions, Path newConnect, List<Integer> unreadable) throws IOException {
		TreeMap<LocalDate, GpwNewConnectDay.Day> batch = new TreeMap<>();
		int rows = 0;
		for (LocalDate session : sessions) {
			if (!batch.isEmpty() && batch.lastKey().getYear() != session.getYear()) {
				rows += GpwNewConnectRaw.write(newConnect, batch);
				batch.clear();
			}
			try {
				batch.put(session, GpwNewConnectDay.parse(cache.read(key(session)), session));
			} catch (IOException e) {
				unreadable.add(time(session));
				out.printf("NewConnect: file of %s not readable (%s)%n", session, e.getMessage());
				LOG.warn("NewConnect file of {} not readable, skipped", session, e);
			}
		}
		if (!batch.isEmpty()) {
			rows += GpwNewConnectRaw.write(newConnect, batch);
		}
		return rows;
	}

	private byte[] day(GpwPageCache cache, LocalDate session) throws IOException {
		String key = key(session);
		if (cache.contains(key)) {
			byte[] cached = cache.read(key);
			if (GpwNewConnectDay.isWorkbook(cached)) {
				return cached;
			}
		}
		for (String candidate : extension.equals(XLS) ? List.of(XLS, XLSX) : List.of(XLSX, XLS)) {
			byte[] body = requester.newConnectDay(URL.formatted(session.format(DateTimeFormatter.BASIC_ISO_DATE), candidate));
			if (GpwNewConnectDay.isWorkbook(body)) {
				cache.write(key, body);
				extension = candidate;
				return body;
			}
		}
		return null;
	}

	private static int time(LocalDate day) {
		return Integer.parseInt(day.format(DateTimeFormatter.BASIC_ISO_DATE));
	}
}
