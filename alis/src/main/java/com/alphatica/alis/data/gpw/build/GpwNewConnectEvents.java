package com.alphatica.alis.data.gpw.build;

import com.alphatica.alis.data.gpw.download.GpwNewConnectRaw;
import com.alphatica.alis.data.gpw.load.GpwEvent;
import com.alphatica.alis.data.gpw.load.GpwEvent.Kind;
import com.alphatica.alis.data.gpw.load.GpwEvent.Severity;
import com.alphatica.alis.data.time.Time;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

final class GpwNewConnectEvents {

	private GpwNewConnectEvents() {
	}

	static Optional<GpwEvent> missing(Path newConnectDirectory) throws IOException {
		List<Integer> sessions = GpwNewConnectRaw.missing(newConnectDirectory);
		if (sessions.isEmpty()) {
			return Optional.empty();
		}
		List<String> dates = sessions.stream().map(session -> new Time(session).toLocalDate().toString()).toList();
		return Optional.of(new GpwEvent(Severity.WARNING, Kind.NEWCONNECT_MISSING, "", new Time(sessions.getFirst()), null,
				"No NewConnect file for " + sessions.size() + (sessions.size() == 1 ? " session: " : " sessions: ") + String.join(", ", dates),
				"Nothing to change: newconnect.pl has no daily file for these sessions, so they have no NewConnect quotes.", false));
	}
}
