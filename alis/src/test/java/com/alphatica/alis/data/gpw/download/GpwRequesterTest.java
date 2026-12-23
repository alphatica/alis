package com.alphatica.alis.data.gpw.download;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GpwRequesterTest {

	private static final byte[] PAGE = "<html>ok</html>".getBytes(StandardCharsets.UTF_8);

	private final FakeHttp http = new FakeHttp();
	private final List<Long> sleeps = new ArrayList<>();
	private final List<String> fetched = new ArrayList<>();
	private final AtomicBoolean cancelled = new AtomicBoolean();
	private long now = 1_000_000;

	@Test
	void shouldWaitDelayAndJitterBetweenRequests() {
		http.answer("a", PAGE);
		http.answer("b", PAGE);
		GpwRequester requester = requester();

		requester.page("a");
		requester.page("b");

		assertEquals(List.of(3500L), sleeps);
	}

	@Test
	void shouldRetryAfterGrowingPausesAndResetAfterSuccess() {
		http.fail("a", 3);
		http.answer("a", PAGE);
		http.fail("b", 1);
		http.answer("b", PAGE);
		GpwRequester requester = requester();

		assertArrayEquals(PAGE, requester.page("a"));
		assertArrayEquals(PAGE, requester.page("b"));

		assertEquals(List.of(30_000L, 60_000L, 120_000L, 3500L, 30_000L), sleeps);
	}

	@Test
	void shouldReportUrlOnceBeforeWaitingAndRetrying() {
		http.answer("a", PAGE);
		http.fail("b", 1);
		http.answer("b", PAGE);
		GpwRequester requester = requester();

		requester.page("a");
		requester.page("b");

		assertEquals(List.of("a 0 0", "b 1 0"), fetched);
		assertEquals(3, http.requests.size());
	}

	@Test
	void shouldStopAtFifthFailureInARow() {
		http.fail("a", 5);
		GpwRequester requester = requester();

		GpwNotRespondingException exception = assertThrows(GpwNotRespondingException.class, () -> requester.page("a"));

		assertEquals("GPW nie odpowiada, postęp zapisany", exception.getMessage());
		assertEquals(List.of(30_000L, 60_000L, 120_000L, 240_000L), sleeps);
		assertEquals(5, http.requests.size());
	}

	@Test
	void shouldTreatTruncatedPageAsFailureButAcceptFragments() {
		http.answer("a", "<html>cut".getBytes(StandardCharsets.UTF_8));
		http.answer("a", PAGE);
		http.answer("card", "<td>PKO</td>".getBytes(StandardCharsets.UTF_8));
		GpwRequester requester = requester();

		assertArrayEquals(PAGE, requester.page("a"));
		assertEquals("<td>PKO</td>", new String(requester.fragment("card"), StandardCharsets.UTF_8));
		assertEquals(30_000L, sleeps.getFirst());
	}

	@Test
	void shouldStopBeforeRequestWhenCancelled() {
		http.answer("a", PAGE);
		cancelled.set(true);
		GpwRequester requester = requester();

		assertThrows(CancellationException.class, () -> requester.page("a"));
		assertTrue(http.requests.isEmpty());
	}

	private GpwRequester requester() {
		return new GpwRequester(http, 3000, () -> 500, () -> now, millis -> {
			sleeps.add(millis);
			now += millis;
		}, cancelled::get, new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8),
				url -> fetched.add(url + " " + http.requests.size() + " " + sleeps.size()));
	}

	static final class FakeHttp implements GpwHttp {
		final List<String> requests = new ArrayList<>();
		private final Map<String, Deque<Object>> answers = new HashMap<>();
		private final Map<String, byte[]> prefixAnswers = new HashMap<>();

		void answer(String url, byte[] body) {
			answers.computeIfAbsent(url, ignored -> new ArrayDeque<>()).add(body);
		}

		void answerAll(String prefix, byte[] body) {
			prefixAnswers.put(prefix, body);
		}

		void fail(String url, int times) {
			for (int i = 0; i < times; i++) {
				answers.computeIfAbsent(url, ignored -> new ArrayDeque<>()).add(new IOException("HTTP 503"));
			}
		}

		@Override
		public byte[] get(String url) throws IOException {
			return respond(url);
		}

		@Override
		public byte[] post(String url, String form) throws IOException {
			return respond(url + "?" + form);
		}

		private byte[] respond(String key) throws IOException {
			requests.add(key);
			Deque<Object> queue = answers.get(key);
			Object answer = queue == null ? null : queue.poll();
			if (answer instanceof IOException e) {
				throw e;
			}
			if (answer == null) {
				answer = prefixAnswers.entrySet().stream().filter(entry -> key.startsWith(entry.getKey())).map(Map.Entry::getValue)
						.findFirst().orElse(null);
			}
			if (answer == null) {
				throw new IOException("HTTP 404");
			}
			return (byte[]) answer;
		}
	}
}
