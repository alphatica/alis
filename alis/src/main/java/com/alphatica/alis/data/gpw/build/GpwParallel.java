package com.alphatica.alis.data.gpw.build;

import com.alphatica.alis.tools.java.TaskExecutor;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.List;
import java.util.concurrent.ExecutionException;

final class GpwParallel {

	interface Task<A, B> {
		B apply(A item) throws IOException;
	}

	private GpwParallel() {
	}

	static <A, B> List<B> map(List<A> items, Task<A, B> task) throws IOException {
		TaskExecutor<B> executor = new TaskExecutor<>();
		items.forEach(item -> executor.submit(() -> task.apply(item)));
		try {
			return executor.getResults();
		} catch (ExecutionException e) {
			if (e.getCause() instanceof IOException io) {
				throw io;
			}
			if (e.getCause() instanceof RuntimeException runtime) {
				throw runtime;
			}
			throw new IOException(e.getCause());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new InterruptedIOException(e.getMessage());
		}
	}
}
