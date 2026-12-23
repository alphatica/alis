package com.alphatica.alis.data.gpw.load;

import com.alphatica.alis.data.market.Delisting;

import java.util.List;

record DelistingFile(List<Delisting> delistings, List<DelistingProblem> problems) {
	public DelistingFile {
		delistings = List.copyOf(delistings);
		problems = List.copyOf(problems);
	}
}
