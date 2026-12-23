package com.alphatica.alis.studio.web;

import com.alphatica.alis.data.gpw.download.GpwProgress;
import com.alphatica.alis.data.gpw.download.GpwStage;

import java.util.function.Consumer;

final class GpwJobProgress implements GpwProgress {

	private final Consumer<Progress> sink;
	private GpwStage stage;
	private int done;
	private int total;
	private long secondsLeft;
	private String file;

	GpwJobProgress(Consumer<Progress> sink) {
		this.sink = sink;
	}

	@Override
	public synchronized void report(GpwStage stage, int done, int total, long secondsLeft) {
		if (stage != this.stage || done >= total) {
			file = null;
		}
		this.stage = stage;
		this.done = done;
		this.total = total;
		this.secondsLeft = secondsLeft;
		send();
	}

	@Override
	public synchronized void file(String file) {
		this.file = file;
		if (stage != null) {
			send();
		}
	}

	private void send() {
		sink.accept(new Progress(stage.name(), done, total, secondsLeft, file));
	}

	record Progress(String stage, int done, int total, long secondsLeft, String file) {
	}
}
