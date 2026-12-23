package com.alphatica.alis.studio.logic.data.gpw;

import com.alphatica.alis.data.gpw.load.GpwEvent;
import com.alphatica.alis.data.gpw.load.GpwEvents;
import com.alphatica.alis.data.gpw.load.GpwLoadResult;
import com.alphatica.alis.data.gpw.load.GpwTransaction;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public final class GpwEventsReport {

	private GpwEventsReport() {
	}

	@SuppressWarnings("java:S106")
	public static void main(String[] args) throws Exception {
		Path directory = args.length > 0 ? Path.of(args[0]) : GpwDataProvider.DEFAULT_DIRECTORY;
		List<GpwTransaction> transactions = GpwDataService.transactions(System.out);
		GpwLoadResult loaded = GpwDataProvider.load(directory);
		List<GpwEvent> events = GpwEvents.collect(directory, loaded.data(), loaded.problems(), transactions);
		Map<String, Integer> counts = new TreeMap<>();
		for (GpwEvent event : events) {
			System.out.printf("%-7s %-8s %-20s %-10s %-4s %s%s%n", event.severity(), event.time() == null ? "" : event.time(),
					event.kind(), event.ticker(), event.held() ? "held" : "", event.description(),
					event.help().isEmpty() ? "" : " [" + event.help() + "]");
			counts.merge(event.severity() + " " + event.kind(), 1, Integer::sum);
		}
		System.out.println("Events: " + events.size());
		counts.forEach((kind, count) -> System.out.printf("  %-30s %d%n", kind, count));
	}
}
