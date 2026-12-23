package com.alphatica.alis.studio.web;

import com.alphatica.alis.data.gpw.download.GpwStage;
import com.alphatica.alis.studio.web.GpwJobProgress.Progress;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GpwJobProgressTest {

	private final List<Progress> sent = new ArrayList<>();
	private final GpwJobProgress progress = new GpwJobProgress(sent::add);

	@Test
	void shouldKeepFileUntilNextFileWithinStage() {
		progress.report(GpwStage.PAGES, 0, 2, -1);
		progress.file("a");
		progress.report(GpwStage.PAGES, 1, 2, 10);
		progress.file("b");

		assertEquals(List.of(new Progress("PAGES", 0, 2, -1, null), new Progress("PAGES", 0, 2, -1, "a"),
				new Progress("PAGES", 1, 2, 10, "a"), new Progress("PAGES", 1, 2, 10, "b")), sent);
	}

	@Test
	void shouldClearFileWhenStageEnds() {
		progress.report(GpwStage.NEWCONNECT, 0, 1, -1);
		progress.file("a");
		progress.report(GpwStage.NEWCONNECT, 1, 1, 0);

		assertEquals(new Progress("NEWCONNECT", 1, 1, 0, null), sent.getLast());
	}

	@Test
	void shouldClearFileWhenStageChanges() {
		progress.report(GpwStage.PAGES, 0, 2, -1);
		progress.file("a");
		progress.report(GpwStage.RAW, 0, 2, -1);

		assertEquals(new Progress("RAW", 0, 2, -1, null), sent.getLast());
	}

	@Test
	void shouldSendFileOnlyAfterFirstStage() {
		progress.file("a");
		progress.report(GpwStage.INSTRUMENTS, 0, 2, -1);

		assertEquals(List.of(new Progress("INSTRUMENTS", 0, 2, -1, null)), sent);
	}
}
