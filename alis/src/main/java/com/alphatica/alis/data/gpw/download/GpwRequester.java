package com.alphatica.alis.data.gpw.download;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

final class GpwRequester {

	private static final Logger LOG = LogManager.getLogger(GpwRequester.class);
	static final String NOT_RESPONDING = "GPW nie odpowiada, postęp zapisany";
	private static final long[] PAUSES = {30_000, 60_000, 120_000, 240_000};

	private final GpwHttp http;
	private final long delayMillis;
	private final LongSupplier jitter;
	private final LongSupplier clock;
	private final Sleeper sleeper;
	private final BooleanSupplier cancelled;
	private final PrintStream log;
	private final Consumer<String> fetching;
	private long lastFinished = -1;

	GpwRequester(GpwHttp http, long delayMillis, LongSupplier jitter, LongSupplier clock, Sleeper sleeper,
				 BooleanSupplier cancelled, PrintStream log, Consumer<String> fetching) {
		this.http = http;
		this.delayMillis = delayMillis;
		this.jitter = jitter;
		this.clock = clock;
		this.sleeper = sleeper;
		this.cancelled = cancelled;
		this.log = log;
		this.fetching = fetching;
	}

	byte[] page(String url) {
		return fetch(() -> http.get(url), url, GpwRequester::isComplete);
	}

	byte[] list(String url, String form) {
		return fetch(() -> http.post(url, form), url, GpwRequester::isComplete);
	}

	byte[] day(String url) {
		return fetch(() -> http.get(url), url, body -> GpwXlsDay.isXls(body) || GpwXlsDay.isNoSession(body));
	}

	byte[] newConnectDay(String url) {
		return fetch(() -> http.get(url), url, body -> GpwNewConnectDay.isWorkbook(body) || GpwNewConnectDay.isMissing(body));
	}

	byte[] monthly(String url) {
		return fetch(() -> http.get(url), url, body -> GpwCapitalizationSheet.isReadable(body) || GpwCapitalizationPdf.isComplete(body) || GpwStatistics.isNotPublished(body));
	}

	byte[] fragment(String url) {
		return fetch(() -> http.get(url), url, body -> true);
	}

	long now() {
		return clock.getAsLong();
	}

	static boolean isComplete(byte[] body) {
		String tail = new String(body, Math.max(0, body.length - 64), Math.min(64, body.length), StandardCharsets.ISO_8859_1);
		return tail.contains("</html>") || tail.contains("</select>") || tail.contains("</option>");
	}

	private byte[] fetch(Call call, String url, Predicate<byte[]> isComplete) {
		fetching.accept(url);
		int failures = 0;
		while (true) {
			checkCancelled();
			throttle();
			checkCancelled();
			Exception failure;
			try {
				byte[] body = call.execute();
				if (isComplete.test(body)) {
					return body;
				}
				failure = new IOException("Truncated response, " + body.length + " bytes");
			} catch (IOException e) {
				failure = e;
			} finally {
				lastFinished = clock.getAsLong();
			}
			failures++;
			if (failures >= PAUSES.length + 1) {
				log.printf("Request %d failed for %s: %s, stopping%n", failures, url, failure);
				LOG.error("Request {} failed for {}, stopping: {}", failures, url, NOT_RESPONDING, failure);
				throw new GpwNotRespondingException(NOT_RESPONDING, failure);
			}
			long pause = PAUSES[failures - 1];
			log.printf("Request %d failed for %s: %s, next try in %d s%n", failures, url, failure, pause / 1000);
			LOG.warn("Request {} failed for {}: {}, next try in {} s", failures, url, failure, pause / 1000);
			sleep(pause);
		}
	}

	private void throttle() {
		if (lastFinished < 0) {
			return;
		}
		long wait = lastFinished + delayMillis + jitter.getAsLong() - clock.getAsLong();
		if (wait > 0) {
			sleep(wait);
		}
	}

	private void sleep(long millis) {
		try {
			sleeper.sleep(millis);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			LOG.warn("Interrupted while waiting");
			throw new CancellationException("Interrupted");
		}
	}

	private void checkCancelled() {
		if (cancelled.getAsBoolean()) {
			LOG.warn("Cancelled, progress saved");
			throw new CancellationException("Cancelled");
		}
	}

	interface Sleeper {
		void sleep(long millis) throws InterruptedException;
	}

	private interface Call {
		byte[] execute() throws IOException;
	}
}
