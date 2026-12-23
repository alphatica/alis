package com.alphatica.alis.data.gpw.load;

import com.alphatica.alis.data.StandardMarketData;

import java.util.List;

public record GpwLoadResult(StandardMarketData data, List<GpwEvent> problems) {
	public GpwLoadResult {
		problems = List.copyOf(problems);
	}
}
