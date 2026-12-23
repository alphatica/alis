package com.alphatica.alis.data.gpw.load;

import com.alphatica.alis.data.gpw.build.GpwDataBuilder;
import com.alphatica.alis.data.gpw.load.GpwEvent.Kind;
import com.alphatica.alis.data.gpw.load.GpwEvent.Severity;
import com.alphatica.alis.data.market.MarketData;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class GpwEvents {

	private static final Logger LOG = LogManager.getLogger(GpwEvents.class);
	private static final Comparator<GpwEvent> ORDER = Comparator
			.comparing((GpwEvent event) -> event.detected() != null)
			.thenComparing((GpwEvent event) -> event.detected() == null ? 0 : event.detected().time(), Comparator.reverseOrder())
			.thenComparing(GpwEvent::kind)
			.thenComparing((GpwEvent event) -> event.time() == null ? Integer.MAX_VALUE : event.time().time(), Comparator.reverseOrder())
			.thenComparing(GpwEvent::severity)
			.thenComparing(GpwEvent::ticker);

	private GpwEvents() {
	}

	public static List<GpwEvent> collect(Path directory, MarketData marketData, List<GpwEvent> loadProblems,
										 List<GpwTransaction> transactions) throws IOException {
		Path data = GpwLoader.dataDirectory(directory);
		Path delistedFile = GpwLoader.rootDirectory(directory).resolve(DelistingLoader.DELISTED_FILE);
		GpwHoldings holdings = new GpwHoldings(transactions);
		List<GpwEvent> stored = new ArrayList<>();
		Path file = data.resolve(GpwEventFile.FILE);
		if (Files.isRegularFile(file)) {
			for (GpwEvent event : GpwEventFile.read(file)) {
				boolean held = !event.ticker().isEmpty() && event.time() != null && holdings.heldBefore(event.ticker(), event.time());
				stored.add(new GpwEvent(event.severity(), event.kind(), event.ticker(), event.time(), event.detected(), event.description(),
						event.help(), held));
			}
		} else {
			LOG.warn("No {} in {}", GpwEventFile.FILE, data);
			stored.add(new GpwEvent(Severity.WARNING, Kind.EVENTS_MISSING, "", null, null, "No " + GpwEventFile.FILE + " in " + data,
					"Nothing to change: the next Update & Load with a new session rebuilds " + GpwEventFile.FILE + ".", false));
		}
		Path problems = data.resolve(GpwEventFile.PROBLEMS_FILE);
		if (Files.isRegularFile(problems)) {
			stored.addAll(GpwEventFile.read(problems));
		}
		GpwLoadedData loaded = new GpwLoadedData(marketData, GpwInstrument.read(data.resolve(GpwDataBuilder.INSTRUMENTS_FILE)),
				GpwInstrument.lines(data.resolve(GpwDataBuilder.ADJUSTMENTS_FILE)),
				DelistingLoader.loadWithProblems(delistedFile).delistings());
		List<GpwEvent> current = GpwLoadEvents.collect(loaded, holdings, delistedFile.toString(), loadProblems);
		GpwBuildEventHelp help = new GpwBuildEventHelp(loaded, holdings, delistedFile.toString(), current);
		List<GpwEvent> events = new ArrayList<>(stored.size() + current.size());
		stored.forEach(event -> events.add(help.complete(event)));
		events.addAll(current);
		events.sort(ORDER);
		return events;
	}
}
