package com.alphatica.alis.studio.web;

import com.alphatica.alis.studio.web.jobs.Job;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

final class JobLines extends OutputStream {

	private final Job job;
	private final ByteArrayOutputStream line = new ByteArrayOutputStream();

	private JobLines(Job job) {
		this.job = job;
	}

	static PrintStream of(Job job) {
		return new PrintStream(new JobLines(job), true, StandardCharsets.UTF_8);
	}

	@Override
	public synchronized void write(int b) {
		if (b == '\n') {
			job.channel().append("lines", line.toString(StandardCharsets.UTF_8));
			line.reset();
		} else {
			line.write(b);
		}
	}
}
