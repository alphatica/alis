package com.alphatica.alis.studio.web;

import io.javalin.config.RoutesConfig;
import io.javalin.http.Context;

import java.util.function.BiFunction;

/**
 * Endpoint returning a table in pages: {@code GET path?offset=0&limit=200}, optionally sorted by a column
 * ({@code &sort=2&descending=true}). The GUI asks for the pages that scroll into view (pagedSource in the GUI's
 * table module).
 */
public final class TableRoutes {
	static final int MAX_LIMIT = 1000;
	private static final int DEFAULT_LIMIT = 200;

	private TableRoutes() {
	}

	/**
	 * @param table computed once per state change, so every page request is cheap
	 */
	public static void paged(RoutesConfig routes, String path, StateCache<Table> table) {
		paged(routes, path, table, (ctx, whole) -> whole);
	}

	public static void paged(RoutesConfig routes, String path, StateCache<Table> table, BiFunction<Context, Table, Table> filter) {
		routes.get(path, ctx -> ctx.json(sorted(ctx, filter.apply(ctx, table.get())).page(intParam(ctx, "offset", 0), Math.min(MAX_LIMIT,
				intParam(ctx, "limit", DEFAULT_LIMIT)))));
	}

	private static Table sorted(Context ctx, Table table) {
		if (ctx.queryParam("sort") == null) {
			return table;
		}
		return table.sortedBy(intParam(ctx, "sort", 0), Boolean.parseBoolean(ctx.queryParam("descending")));
	}

	private static int intParam(Context ctx, String name, int defaultValue) {
		String value = ctx.queryParam(name);
		if (value == null) {
			return defaultValue;
		}
		try {
			return Math.max(0, Integer.parseInt(value));
		} catch (NumberFormatException e) {
			throw new ValidationException("Invalid " + name + ": " + value);
		}
	}
}
