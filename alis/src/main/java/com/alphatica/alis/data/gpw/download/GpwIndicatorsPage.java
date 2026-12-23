package com.alphatica.alis.data.gpw.download;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class GpwIndicatorsPage {

	private static final String DOMESTIC = "footable_K";
	private static final String FOREIGN = "footable_Z";
	private static final Pattern HEADER = Pattern.compile("<th[^>]*>(.*?)</th>", Pattern.DOTALL);
	private static final Pattern ROW = Pattern.compile("<tr[^>]*>(.*?)</tr>", Pattern.DOTALL);
	private static final Pattern CELL = Pattern.compile("<td[^>]*>(.*?)</td>", Pattern.DOTALL);
	private static final Pattern TAG = Pattern.compile("<[^>]*>");
	private static final Pattern SPACES = Pattern.compile("\\s+");

	private GpwIndicatorsPage() {
	}

	record Table(List<String> header, List<List<String>> rows) {
	}

	static Table parse(byte[] page) throws IOException {
		String text = new String(page, StandardCharsets.UTF_8);
		String domestic = table(text, DOMESTIC);
		if (domestic == null) {
			throw new IOException("No table " + DOMESTIC + " on the indicators page");
		}
		List<List<String>> rows = new ArrayList<>(rows(domestic));
		String foreign = table(text, FOREIGN);
		if (foreign != null) {
			rows.addAll(rows(foreign));
		}
		return new Table(texts(HEADER, domestic), rows);
	}

	private static String table(String text, String id) {
		int start = text.indexOf("id=\"" + id + "\"");
		if (start < 0) {
			return null;
		}
		int end = text.indexOf("</table>", start);
		return end < 0 ? text.substring(start) : text.substring(start, end);
	}

	private static List<List<String>> rows(String table) {
		List<List<String>> rows = new ArrayList<>();
		Matcher row = ROW.matcher(table);
		while (row.find()) {
			List<String> cells = texts(CELL, row.group(1));
			if (!cells.isEmpty()) {
				rows.add(cells);
			}
		}
		return rows;
	}

	private static List<String> texts(Pattern pattern, String html) {
		List<String> texts = new ArrayList<>();
		Matcher matcher = pattern.matcher(html);
		while (matcher.find()) {
			texts.add(text(matcher.group(1)));
		}
		return texts;
	}

	static String text(String html) {
		String text = TAG.matcher(html).replaceAll(" ")
				.replace("&nbsp;", " ")
				.replace(' ', ' ')
				.replace("&lt;", "<")
				.replace("&gt;", ">")
				.replace("&quot;", "\"")
				.replace("&#39;", "'")
				.replace("&amp;", "&");
		return SPACES.matcher(text).replaceAll(" ").strip();
	}
}
