package com.alphatica.alis.data.gpw.download;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts quotes from an archive page of gpw.pl.
 */
class GpwPageParser {

	private static final Pattern TABLE = Pattern.compile("<table class=\"table footable[^>]*>(.*?)</table>", Pattern.DOTALL);
	private static final Pattern HEADER = Pattern.compile("<th[^>]*>(.*?)</th>", Pattern.DOTALL);
	private static final Pattern ROW = Pattern.compile("<tr>(.*?)</tr>", Pattern.DOTALL);
	private static final Pattern CELL = Pattern.compile("<td[^>]*>(.*?)</td>", Pattern.DOTALL);

	public List<String> headers(byte[] page) {
		Matcher table = TABLE.matcher(new String(page, StandardCharsets.UTF_8));
		return table.find() ? cleanedMatches(HEADER, table.group(1)) : List.of();
	}

	public List<List<String>> cellTexts(byte[] page) {
		Matcher table = TABLE.matcher(new String(page, StandardCharsets.UTF_8));
		if (!table.find()) {
			return List.of();
		}
		List<List<String>> rows = new ArrayList<>();
		for (String row : rawMatches(ROW, table.group(1))) {
			List<String> cells = new ArrayList<>();
			Matcher cell = CELL.matcher(row);
			while (cell.find()) {
				cells.add(cell.group(1).strip());
			}
			if (!cells.isEmpty()) {
				rows.add(cells);
			}
		}
		return rows;
	}

	private static List<String> rawMatches(Pattern pattern, String text) {
		List<String> found = new ArrayList<>();
		Matcher matcher = pattern.matcher(text);
		while (matcher.find()) {
			found.add(matcher.group(1));
		}
		return found;
	}

	private static List<String> cleanedMatches(Pattern pattern, String text) {
		List<String> found = new ArrayList<>();
		Matcher matcher = pattern.matcher(text);
		while (matcher.find()) {
			found.add(clean(matcher.group(1)));
		}
		return found;
	}

	/** Strips tags and collapses white space - hand written, because this runs on millions of cells. */
	private static String clean(String html) {
		StringBuilder text = new StringBuilder(html.length());
		boolean inTag = false;
		boolean lastWasSpace = true;
		for (int i = 0; i < html.length(); i++) {
			char c = html.charAt(i);
			if (c == '<') {
				inTag = true;
			} else if (c == '>') {
				inTag = false;
			} else if (!inTag) {
				lastWasSpace = appendChar(text, c, lastWasSpace);
			}
		}
		return text.toString().trim();
	}

	private static boolean appendChar(StringBuilder text, char c, boolean lastWasSpace) {
		char normalized = c == '\u00A0' ? ' ' : c;
		if (Character.isWhitespace(normalized)) {
			if (!lastWasSpace) {
				text.append(' ');
			}
			return true;
		}
		text.append(normalized);
		return false;
	}
}
