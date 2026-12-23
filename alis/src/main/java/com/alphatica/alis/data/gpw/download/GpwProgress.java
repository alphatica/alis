package com.alphatica.alis.data.gpw.download;

public interface GpwProgress {

	void report(GpwStage stage, int done, int total, long secondsLeft);

	default void file(String file) {
	}
}
