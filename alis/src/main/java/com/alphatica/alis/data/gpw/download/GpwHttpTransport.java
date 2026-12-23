package com.alphatica.alis.data.gpw.download;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.zip.GZIPInputStream;

public final class GpwHttpTransport implements GpwHttp, AutoCloseable {

	private static final Logger LOG = LogManager.getLogger(GpwHttpTransport.class);
	private static final String USER_AGENT = "alis-gpw-downloader/1.0 (+https://github.com/alphatica/alis)";
	private static final Duration REQUEST_TIMEOUT = Duration.ofMinutes(5);
	private static final long CANCEL_CHECK_NANOS = Duration.ofSeconds(1).toNanos();

	private final HttpClient client = HttpClient.newBuilder()
			.version(HttpClient.Version.HTTP_1_1)
			.followRedirects(HttpClient.Redirect.NORMAL)
			.connectTimeout(Duration.ofSeconds(30))
			.build();
	private final Duration timeout;
	private final BooleanSupplier cancelled;

	GpwHttpTransport() {
		this(() -> false);
	}

	public GpwHttpTransport(BooleanSupplier cancelled) {
		this(REQUEST_TIMEOUT, cancelled);
	}

	GpwHttpTransport(Duration timeout, BooleanSupplier cancelled) {
		this.timeout = timeout;
		this.cancelled = cancelled;
	}

	@Override
	public byte[] get(String url) throws IOException {
		return execute(baseRequest(url).GET().build());
	}

	@Override
	public byte[] post(String url, String form) throws IOException {
		return execute(baseRequest(url)
				.header("Content-Type", "application/x-www-form-urlencoded")
				.POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.US_ASCII))
				.build());
	}

	@Override
	public void close() {
		client.close();
	}

	private HttpRequest.Builder baseRequest(String url) {
		return HttpRequest.newBuilder(URI.create(url))
				.header("User-Agent", USER_AGENT)
				.header("Accept-Encoding", "gzip")
				.timeout(timeout);
	}

	private byte[] execute(HttpRequest request) throws IOException {
		LOG.info("{} {}", request.method(), request.uri());
		long started = System.nanoTime();
		try {
			byte[] body = receive(request);
			LOG.info("{} {} -> 200, {} bytes, {} ms", request.method(), request.uri(), body.length, millisSince(started));
			return body;
		} catch (IOException | CancellationException e) {
			LOG.warn("{} {} -> failed after {} ms: {}", request.method(), request.uri(), millisSince(started), e.toString());
			throw e;
		}
	}

	private byte[] receive(HttpRequest request) throws IOException {
		HttpResponse<byte[]> response = await(client.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray()), request.uri());
		byte[] body = decoded(response);
		if (response.statusCode() != 200) {
			throw new IOException("HTTP " + response.statusCode() + ", " + body.length + " bytes");
		}
		return body;
	}

	private HttpResponse<byte[]> await(CompletableFuture<HttpResponse<byte[]>> future, URI uri) throws IOException {
		long deadline = System.nanoTime() + timeout.toNanos();
		try {
			HttpResponse<byte[]> response = null;
			while (response == null) {
				response = poll(future, nanosLeft(future, deadline));
			}
			return response;
		} catch (InterruptedException e) {
			future.cancel(true);
			Thread.currentThread().interrupt();
			throw new InterruptedIOException("Interrupted: " + uri);
		} catch (ExecutionException e) {
			throw e.getCause() instanceof IOException io ? io : new IOException(e.getCause());
		}
	}

	private long nanosLeft(CompletableFuture<?> future, long deadline) throws HttpTimeoutException {
		if (cancelled.getAsBoolean()) {
			future.cancel(true);
			throw new CancellationException("Cancelled");
		}
		long left = deadline - System.nanoTime();
		if (left <= 0) {
			future.cancel(true);
			throw new HttpTimeoutException("No complete response in " + timeout.toMillis() + " ms");
		}
		return Math.min(left, CANCEL_CHECK_NANOS);
	}

	private static <T> T poll(CompletableFuture<T> future, long nanos) throws InterruptedException, ExecutionException {
		try {
			return future.get(nanos, TimeUnit.NANOSECONDS);
		} catch (TimeoutException e) {
			return null;
		}
	}

	private static long millisSince(long started) {
		return (System.nanoTime() - started) / 1_000_000;
	}

	private static byte[] decoded(HttpResponse<byte[]> response) throws IOException {
		boolean gzipped = response.headers()
				.firstValue("Content-Encoding")
				.map("gzip"::equalsIgnoreCase)
				.orElse(false);
		if (!gzipped) {
			return response.body();
		}
		try (InputStream stream = new GZIPInputStream(new ByteArrayInputStream(response.body()))) {
			return stream.readAllBytes();
		}
	}
}
