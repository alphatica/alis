package com.alphatica.alis.data.gpw.download;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

final class GpwCapitalizationPdf {

	private static final String POLISH_TITLE = "według kapitalizacji";
	private static final Pattern ENGLISH_TITLE = Pattern.compile("Domestic (shares|companies) by market capitali[sz]ation");
	private static final Pattern NUMBER = Pattern.compile("\\d+");
	private static final Pattern VALUE = Pattern.compile("[\\d ,.-]+");
	private static final double LINE_TOLERANCE = 3.0;
	private static final double CELL_GAP = 1.5;
	private static final double COLUMN_TOLERANCE = 6.0;
	private static final int COLUMNS = 10;
	private static final int TAIL = 1024;

	private GpwCapitalizationPdf() {
	}

	static boolean isComplete(byte[] body) {
		if (body.length < 5 || !"%PDF-".equals(new String(body, 0, 5, StandardCharsets.ISO_8859_1))) {
			return false;
		}
		int from = Math.max(0, body.length - TAIL);
		return new String(body, from, body.length - from, StandardCharsets.ISO_8859_1).contains("%%EOF");
	}

	static List<List<String>> parse(byte[] pdf) throws IOException {
		List<List<String>> rows = new ArrayList<>();
		try (PDDocument document = Loader.loadPDF(pdf)) {
			for (int page = 1; page <= document.getNumberOfPages(); page++) {
				Collector collector = new Collector();
				collector.setStartPage(page);
				collector.setEndPage(page);
				String text = collector.getText(document);
				if (text.contains(POLISH_TITLE) || ENGLISH_TITLE.matcher(text).find()) {
					rows.addAll(rows(lines(collector.characters), page));
				}
			}
		}
		check(rows);
		return rows.stream().map(GpwCapitalizationPdf::withEmptyIsin).toList();
	}

	private static List<List<Cell>> lines(List<TextPosition> characters) {
		List<TextPosition> sorted = new ArrayList<>(characters);
		sorted.sort(Comparator.comparingDouble(TextPosition::getYDirAdj));
		List<List<TextPosition>> lines = new ArrayList<>();
		double lastY = Double.NEGATIVE_INFINITY;
		for (TextPosition character : sorted) {
			if (lines.isEmpty() || character.getYDirAdj() - lastY > LINE_TOLERANCE) {
				lines.add(new ArrayList<>());
			}
			lines.getLast().add(character);
			lastY = character.getYDirAdj();
		}
		return lines.stream().map(GpwCapitalizationPdf::cells).filter(GpwCapitalizationPdf::isCompany).toList();
	}

	private static List<Cell> cells(List<TextPosition> line) {
		List<TextPosition> sorted = new ArrayList<>(line);
		sorted.sort(Comparator.comparingDouble(TextPosition::getXDirAdj));
		List<Cell> cells = new ArrayList<>();
		StringBuilder text = new StringBuilder();
		TextPosition previous = null;
		for (TextPosition character : sorted) {
			if (previous != null && character.getXDirAdj() - right(previous) > CELL_GAP) {
				add(cells, text, previous);
				text.setLength(0);
			}
			text.append(character.getUnicode());
			previous = character;
		}
		if (previous != null) {
			add(cells, text, previous);
		}
		return cells;
	}

	private static void add(List<Cell> cells, StringBuilder text, TextPosition last) {
		String stripped = text.toString().strip();
		if (!stripped.isEmpty()) {
			cells.add(new Cell(stripped, right(last)));
		}
	}

	private static double right(TextPosition character) {
		return character.getXDirAdj() + character.getWidthDirAdj();
	}

	private static boolean isCompany(List<Cell> cells) {
		return cells.size() >= 2 && NUMBER.matcher(cells.getFirst().text()).matches() && !VALUE.matcher(cells.get(1).text()).matches();
	}

	private static List<List<String>> rows(List<List<Cell>> lines, int page) throws IOException {
		double[] edges = edges(lines, page);
		List<List<String>> rows = new ArrayList<>();
		for (List<Cell> line : lines) {
			String[] row = new String[COLUMNS];
			Arrays.fill(row, "");
			row[0] = line.getFirst().text();
			row[1] = line.get(1).text();
			for (Cell cell : line.subList(2, line.size())) {
				int column = nearest(edges, cell.right());
				if (!row[column].isEmpty() || Math.abs(edges[column] - cell.right()) > COLUMN_TOLERANCE) {
					throw new IOException("page " + page + ", row " + row[0] + ": value '" + cell.text() + "' does not fit a column");
				}
				row[column] = cell.text();
			}
			rows.add(List.of(row));
		}
		return rows;
	}

	private static double[] edges(List<List<Cell>> lines, int page) throws IOException {
		List<List<Cell>> complete = lines.stream().filter(line -> line.size() == COLUMNS).toList();
		if (complete.isEmpty()) {
			throw new IOException("page " + page + ": no complete row");
		}
		double[] edges = new double[COLUMNS];
		for (int column = 0; column < COLUMNS; column++) {
			int index = column;
			double[] rights = complete.stream().mapToDouble(line -> line.get(index).right()).sorted().toArray();
			edges[column] = rights[rights.length / 2];
		}
		return edges;
	}

	private static int nearest(double[] edges, double right) {
		int best = 2;
		for (int column = 3; column < COLUMNS; column++) {
			if (Math.abs(edges[column] - right) < Math.abs(edges[best] - right)) {
				best = column;
			}
		}
		return best;
	}

	private static void check(List<List<String>> rows) throws IOException {
		if (rows.isEmpty()) {
			throw new IOException("no capitalisation table");
		}
		for (int index = 0; index < rows.size(); index++) {
			if (!Integer.toString(index + 1).equals(rows.get(index).getFirst())) {
				throw new IOException("row " + (index + 1) + " has number " + rows.get(index).getFirst());
			}
		}
	}

	private static List<String> withEmptyIsin(List<String> row) {
		List<String> cells = new ArrayList<>(COLUMNS + 1);
		cells.add(row.getFirst());
		cells.add("");
		cells.addAll(row.subList(1, COLUMNS));
		return List.copyOf(cells);
	}

	private record Cell(String text, double right) {
	}

	private static final class Collector extends PDFTextStripper {
		private final List<TextPosition> characters = new ArrayList<>();

		Collector() {
			setSortByPosition(true);
		}

		@Override
		protected void writeString(String text, List<TextPosition> positions) throws IOException {
			characters.addAll(positions);
			super.writeString(text, positions);
		}
	}
}
