package com.alphatica.alis.studio.web;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.alphatica.alis.data.gpw.download.GpwNotRespondingException;
import com.alphatica.alis.data.gpw.download.GpwStatus;
import com.alphatica.alis.data.gpw.load.GpwEvent;
import com.alphatica.alis.data.loader.DataProcessingException;
import com.alphatica.alis.studio.logic.data.gpw.GpwDataProvider;
import com.alphatica.alis.studio.logic.data.gpw.GpwDataService;
import com.alphatica.alis.studio.logic.table.Column;
import com.alphatica.alis.studio.state.AppState;
import com.alphatica.alis.studio.web.jobs.Job;
import com.alphatica.alis.studio.web.jobs.JobRegistry;
import com.alphatica.alis.studio.web.jobs.JobWork;
import com.alphatica.alis.studio.web.live.LiveHub;
import io.javalin.config.RoutesConfig;
import io.javalin.http.Context;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.alphatica.alis.data.loader.DataProcessingException.Reason.NO_DATA;

final class GpwDataApi {

	private static final Logger LOG = LogManager.getLogger(GpwDataApi.class);
	static final List<Column> EVENT_COLUMNS = List.of(Column.date("Detected"), Column.text("Kind"), Column.date("Date"),
			Column.text("Severity"), Column.text("Ticker"), Column.text("Held"), Column.text("Description"), Column.text("Help"));
	private static final int TICKER_COLUMN = 4;
	private static final String PATH = "/api/data";
	private static final String NO_EVENTS = "No events. Load GPW data first.";
	private static final String UPDATE_JOB = "gpw";
	private static final String LOAD_JOB = "data";

	private final JobRegistry jobs;
	private final LiveHub hub;
	private final Path directory;
	private volatile List<GpwEvent> events = List.of();
	private final StateCache<Table> eventTable = new StateCache<>(() -> eventTable(events), () -> events);

	GpwDataApi(JobRegistry jobs, LiveHub hub, Path directory) {
		this.jobs = jobs;
		this.hub = hub;
		this.directory = directory;
	}

	void register(RoutesConfig routes) {
		routes.get(PATH + "/gpw/status", ctx -> ctx.json(GpwStatus.read(directory, LocalDate.now())));
		routes.post(PATH + "/update-load", this::updateAndLoad);
		routes.post(PATH + "/load", ctx -> start(ctx, LOAD_JOB, job -> load(job, () -> GpwDataService.load(directory, JobLines.of(job)))));
		routes.post(PATH + "/load-directory", ctx -> {
			Path source = directory(ctx.bodyAsClass(DirectoryRequest.class).directory());
			start(ctx, LOAD_JOB, job -> load(job, () -> GpwDataService.loadDirectory(source, JobLines.of(job))));
		});
		TableRoutes.paged(routes, PATH + "/gpw/events", eventTable, (ctx, table) -> byTicker(table, ctx.queryParam("ticker")));
	}

	static Table eventTable(List<GpwEvent> events) {
		List<Object[]> rows = events.stream().map(event -> new Object[]{event.detected() == null ? null : event.detected().time(),
				kind(event.kind()), event.time() == null ? null : event.time().time(), label(event.severity().name()), event.ticker(),
				event.held() ? "yes" : "", event.description(), event.help()}).toList();
		return new Table(EVENT_COLUMNS, rows, NO_EVENTS);
	}

	private static String kind(GpwEvent.Kind kind) {
		return switch (kind) {
			case ISIN_CHANGE -> "ISIN change";
			case MOVED_TO_MAIN -> "Moved to main market";
			case MOVED_TO_NEWCONNECT -> "Moved to NewConnect";
			case NEWCONNECT_MISSING -> "NewConnect missing";
			default -> label(kind.name());
		};
	}

	private static String label(String name) {
		String words = name.toLowerCase(Locale.ROOT).replace('_', ' ');
		return Character.toUpperCase(words.charAt(0)) + words.substring(1);
	}

	static Table byTicker(Table table, String ticker) {
		if (ticker == null || ticker.isBlank()) {
			return table;
		}
		String wanted = ticker.strip();
		return new Table(table.columns(), table.rows().stream().filter(row -> wanted.equalsIgnoreCase((String) row[TICKER_COLUMN])).toList(),
				table.emptyMessage());
	}

	private void updateAndLoad(Context ctx) throws IOException {
		UpdateRequest request = ctx.body().isBlank() ? null : ctx.bodyAsClass(UpdateRequest.class);
		boolean full = request != null && Boolean.TRUE.equals(request.full());
		Optional<String> notConfirmed = GpwDataService.notConfirmed(GpwStatus.read(directory, LocalDate.now()), full);
		if (notConfirmed.isPresent()) {
			throw new ValidationException(notConfirmed.get());
		}
		start(ctx, UPDATE_JOB, job -> {
			AtomicBoolean cancelled = new AtomicBoolean();
			job.onCancel(() -> cancelled.set(true));
			PrintStream out = JobLines.of(job);
			if (download(job, full, cancelled, out)) {
				load(job, () -> GpwDataService.load(directory, out));
			}
		});
	}

	private boolean download(Job job, boolean full, AtomicBoolean cancelled, PrintStream out) throws IOException {
		status("Downloading GPW data...");
		try {
			GpwDataService.download(directory, full, new GpwJobProgress(progress -> job.channel().replace("progress", progress)),
					cancelled::get, out);
			return true;
		} catch (CancellationException e) {
			LOG.warn("GPW download cancelled, progress saved");
			out.println("Cancelled, progress saved");
			status("Download cancelled");
			return false;
		} catch (GpwNotRespondingException e) {
			LOG.error("GPW not responding", e);
			status("GPW not responding");
			throw new ValidationException(e.getMessage());
		} catch (IllegalStateException e) {
			status("Download failed");
			throw new ValidationException(e.getMessage());
		}
	}

	private void start(Context ctx, String type, JobWork work) {
		Job job = jobs.start(type, work);
		ctx.json(Map.of("jobId", job.id()));
	}

	private void load(Job job, Loader loader) throws IOException {
		status("Loading data...");
		GpwDataService.Loaded loaded;
		try {
			loaded = loader.load();
		} catch (DataProcessingException e) {
			status(e.getReason() == NO_DATA ? "No data found" : "Unable to load data");
			throw e.getReason() == NO_DATA ? new ValidationException("No GPW data - use Update & Load first") : e;
		} catch (IllegalArgumentException | IllegalStateException e) {
			status("Unable to load data");
			throw new ValidationException(e.getMessage());
		}
		events = loaded.events();
		AppState.setMarketData(loaded.result().data());
		status("Data loaded");
		hub.broadcast("data-loaded", null);
		loaded.result().problems().forEach(problem -> job.channel().append("lines", problem));
	}

	private void status(String status) {
		AppState.setDataStatus(status);
		hub.broadcast("data-status", status);
	}

	private static Path directory(String value) {
		if (value == null || value.isBlank()) {
			throw new ValidationException("Enter the GPW data directory");
		}
		Path path = Path.of(value.trim());
		if (!Files.isDirectory(path)) {
			throw new ValidationException("Not a directory: " + path);
		}
		return path;
	}

	static Path defaultDirectory() {
		return GpwDataProvider.DEFAULT_DIRECTORY;
	}

	record UpdateRequest(Boolean full) {
	}

	record DirectoryRequest(String directory) {
	}

	private interface Loader {
		GpwDataService.Loaded load() throws IOException;
	}
}
