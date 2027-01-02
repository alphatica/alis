package com.alphatica.alis.studio.web;

import com.alphatica.alis.data.market.MarketData;
import com.alphatica.alis.studio.logic.data.MarketsSummary;
import com.alphatica.alis.studio.state.AppState;
import io.javalin.config.RoutesConfig;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class DataApi {
	private static final String PATH = "/api/data";
	private static final String NO_MARKETS = "No data loaded. Use Update & Load first.";

	private final StateCache<Table> markets = new StateCache<>(DataApi::markets, AppState::getMarketData);

	void register(RoutesConfig routes) {
		TableRoutes.paged(routes, PATH + "/markets", markets);
		routes.get(PATH + "/directories", ctx -> ctx.json(listing(ctx.queryParam("path"))));
	}

	private static Path directory(String value) {
		Path directory = Path.of(value.trim());
		if (!Files.isDirectory(directory)) {
			throw new ValidationException("Not a directory: " + directory);
		}
		return directory;
	}

	/** Subdirectories of {@code value}, or of the user's home directory when it is empty. Hidden ones are left out. */
	private static DirectoryListing listing(String value) {
		Path directory = value == null || value.isBlank()
				? Path.of(System.getProperty("user.home"))
				: directory(value);
		directory = directory.toAbsolutePath().normalize();
		List<DirectoryEntry> entries = new ArrayList<>();
		try (DirectoryStream<Path> children = Files.newDirectoryStream(directory, DataApi::isVisibleDirectory)) {
			for (Path child : children) {
				entries.add(new DirectoryEntry(child.getFileName().toString(), child.toString()));
			}
		} catch (IOException | UncheckedIOException e) {
			throw new ValidationException("Cannot read directory: " + directory);
		}
		entries.sort(Comparator.comparing(DirectoryEntry::name, String.CASE_INSENSITIVE_ORDER));
		Path parent = directory.getParent();
		return new DirectoryListing(directory.toString(), parent == null ? null : parent.toString(), entries);
	}

	private static boolean isVisibleDirectory(Path path) {
		try {
			return Files.isDirectory(path) && !Files.isHidden(path) && !path.getFileName().toString().startsWith(".");
		} catch (IOException e) {
			return false;
		}
	}

	private static Table markets() {
		MarketData marketData = AppState.getMarketData();
		List<Object[]> rows = marketData == null ? List.of() : MarketsSummary.rows(marketData);
		return new Table(MarketsSummary.COLUMNS, rows, NO_MARKETS);
	}

	record DirectoryListing(String path, String parent, List<DirectoryEntry> directories) {
	}

	record DirectoryEntry(String name, String path) {
	}
}
