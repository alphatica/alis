package com.alphatica.alis.data.gpw.load;

import com.alphatica.alis.data.gpw.load.GpwEvent.Kind;
import com.alphatica.alis.data.time.Time;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class GpwEventLog {

	private static final Set<Kind> STATE = EnumSet.of(Kind.MISSING_SESSION, Kind.MARKET_RENAMED, Kind.SERIES_SKIPPED, Kind.ISIN_NOT_JOINED,
			Kind.RAW_PROBLEM, Kind.NEWCONNECT_MISSING);
	private static final Comparator<GpwEvent> FILE_ORDER = Comparator
			.comparingInt((GpwEvent event) -> event.time() == null ? 0 : event.time().time())
			.thenComparing(GpwEvent::kind)
			.thenComparing(GpwEvent::ticker)
			.thenComparing(GpwEvent::description);

	private GpwEventLog() {
	}

	public static boolean isState(Kind kind) {
		return STATE.contains(kind);
	}

	public static List<GpwEvent> merge(List<GpwEvent> log, List<GpwEvent> current, Time today) {
		Map<String, GpwEvent> previous = new HashMap<>();
		Map<String, GpwEvent> merged = new LinkedHashMap<>();
		for (GpwEvent event : log) {
			previous.put(key(event), event);
			if (!isState(event.kind())) {
				merged.put(key(event), event);
			}
		}
		Map<String, GpwEvent> found = new LinkedHashMap<>();
		for (GpwEvent event : current) {
			found.merge(key(event), event, (first, second) -> new GpwEvent(first.severity(), first.kind(), first.ticker(), first.time(),
					first.detected(), first.description() + "; " + second.description(), first.help(), false));
		}
		found.forEach((key, event) -> {
			GpwEvent seen = previous.get(key);
			Time detected = event.detected() == null ? today : event.detected();
			if (seen != null) {
				detected = seen.detected();
			}
			merged.put(key, new GpwEvent(event.severity(), event.kind(), event.ticker(), event.time(), detected, event.description(),
					event.help(), false));
		});
		return merged.values().stream().sorted(FILE_ORDER).toList();
	}

	private static String key(GpwEvent event) {
		return event.kind() + "," + event.ticker() + "," + (event.time() == null ? "-" + event.description() : event.time().time());
	}
}
