package com.alphatica.alis.data.gpw.download;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class GpwHttpTransportTest {

	private static final byte[] PAGE = "<html>ok</html>".getBytes(StandardCharsets.UTF_8);
	private static final Duration LIMIT = Duration.ofSeconds(10);

	private final CountDownLatch release = new CountDownLatch(1);
	private final ExecutorService executor = Executors.newCachedThreadPool();
	private HttpServer server;

	@BeforeEach
	void startServer() throws IOException {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.setExecutor(executor);
		server.createContext("/page", exchange -> respond(exchange, 200, PAGE));
		server.createContext("/gzip", exchange -> {
			exchange.getResponseHeaders().add("Content-Encoding", "gzip");
			respond(exchange, 200, gzip(PAGE));
		});
		server.createContext("/error", exchange -> respond(exchange, 500, PAGE));
		server.createContext("/stalled-body", exchange -> {
			exchange.sendResponseHeaders(200, 0);
			try (OutputStream body = exchange.getResponseBody()) {
				body.write(PAGE, 0, 5);
				body.flush();
				await();
			}
		});
		server.createContext("/stalled-headers", exchange -> {
			await();
			respond(exchange, 200, PAGE);
		});
		server.start();
	}

	@AfterEach
	void stopServer() {
		release.countDown();
		server.stop(0);
		executor.shutdownNow();
	}

	@Test
	void shouldReturnBody() throws IOException {
		try (GpwHttpTransport transport = new GpwHttpTransport()) {
			assertArrayEquals(PAGE, transport.get(url("/page")));
		}
	}

	@Test
	void shouldDecodeGzippedBody() throws IOException {
		try (GpwHttpTransport transport = new GpwHttpTransport()) {
			assertArrayEquals(PAGE, transport.get(url("/gzip")));
		}
	}

	@Test
	void shouldFailOnStatusOtherThan200() {
		try (GpwHttpTransport transport = new GpwHttpTransport()) {
			IOException e = assertThrows(IOException.class, () -> transport.get(url("/error")));
			assertEquals("HTTP 500, " + PAGE.length + " bytes", e.getMessage());
		}
	}

	@Test
	void shouldStopWaitingForBodyAfterRequestTimeout() {
		try (GpwHttpTransport transport = new GpwHttpTransport(Duration.ofMillis(300), () -> false)) {
			HttpTimeoutException e = assertTimeoutPreemptively(LIMIT,
					() -> assertThrows(HttpTimeoutException.class, () -> transport.get(url("/stalled-body"))));
			assertEquals("No complete response in 300 ms", e.getMessage());
		}
	}

	@Test
	void shouldStopWaitingForHeadersAfterRequestTimeout() {
		try (GpwHttpTransport transport = new GpwHttpTransport(Duration.ofMillis(300), () -> false)) {
			assertTimeoutPreemptively(LIMIT, () -> assertThrows(HttpTimeoutException.class, () -> transport.get(url("/stalled-headers"))));
		}
	}

	@Test
	void shouldAbortRequestInProgressWhenCancelled() {
		AtomicInteger checks = new AtomicInteger();
		try (GpwHttpTransport transport = new GpwHttpTransport(Duration.ofMinutes(5), () -> checks.incrementAndGet() > 1)) {
			assertTimeoutPreemptively(LIMIT, () -> assertThrows(CancellationException.class, () -> transport.get(url("/stalled-body"))));
			assertEquals(2, checks.get());
		}
	}

	@Test
	void shouldFailWhenAlreadyCancelled() {
		try (GpwHttpTransport transport = new GpwHttpTransport(Duration.ofMinutes(5), () -> true)) {
			assertThrows(CancellationException.class, () -> transport.post(url("/page"), "a=1"));
		}
	}

	private String url(String path) {
		return "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort() + path;
	}

	private void await() {
		try {
			release.await(LIMIT.toSeconds(), TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private static void respond(HttpExchange exchange, int status, byte[] body) throws IOException {
		exchange.sendResponseHeaders(status, body.length);
		try (OutputStream stream = exchange.getResponseBody()) {
			stream.write(body);
		}
	}

	private static byte[] gzip(byte[] data) throws IOException {
		ByteArrayOutputStream buffer = new ByteArrayOutputStream();
		try (GZIPOutputStream stream = new GZIPOutputStream(buffer)) {
			stream.write(data);
		}
		return buffer.toByteArray();
	}
}
