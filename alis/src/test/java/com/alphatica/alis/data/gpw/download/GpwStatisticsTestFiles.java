package com.alphatica.alis.data.gpw.download;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

final class GpwStatisticsTestFiles {

	static final byte[] NOT_FOUND = "<html><head><title>Główny Rynek GPW - 404</title></head><body>404</body></html>"
			.getBytes(StandardCharsets.UTF_8);
	static final String MONTHLY_PREFIX = "https://www.gpw.pl/pub/GPW/statystyki/statystyki_miesieczne/";
	static final String MONTHLY_URL = MONTHLY_PREFIX + "%s_GPW.xls";
	static final String PDF_URL = MONTHLY_PREFIX + "%s_GPW.pdf";
	static final String PDF_TITLE = "Domestic shares by market capitalization (eop)";
	private static final float[] RIGHT_EDGES = {40, 0, 200, 260, 320, 380, 450, 500, 550, 590};
	private static final float NAME_LEFT = 50;
	private static final float FONT_SIZE = 8;
	static final String INDICATORS_URL = "https://www.gpw.pl/wskazniki";

	private GpwStatisticsTestFiles() {
	}

	static byte[] kap(boolean withIsin, List<List<Object>> rows) {
		try (HSSFWorkbook workbook = new HSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			workbook.createSheet("akcje").createRow(0).createCell(0).setCellValue("Akcje");
			Sheet sheet = workbook.createSheet("kap");
			sheet.createRow(1).createCell(0).setCellValue("Spółki krajowe według kapitalizacji (na koniec okresu)");
			List<String> header = withIsin
					? List.of(" Lp.", "              ISIN", "Nazwa", "(mln)", "", "", "", "(mln zł)", "C/Z", "C/WK", "(%)")
					: List.of(" Lp.", "Nazwa", "(mln)", "", "", "", "(mln zł)", "C/Z", "C/WK", "(%)");
			cells(sheet.createRow(4), List.copyOf(header));
			cells(sheet.createRow(5), List.of(" No", "Security"));
			for (int i = 0; i < rows.size(); i++) {
				cells(sheet.createRow(8 + i), rows.get(i));
			}
			workbook.write(out);
			return out.toByteArray();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	static byte[] indicatorsPage(String domesticRows, String foreignRows) {
		String head = "<thead><tr><th class=\"right\">Lp</th><th>Kod</th><th>Nazwa</th><th>Sektor</th>"
				+ "<th>Liczba wyemitowanych akcji</th><th>Wartość rynkowa (mln zł)</th><th>Raport finansowy<br/> Data</th>"
				+ "<th>C/Z</th></tr></thead>";
		return ("<html><body><table class=\"table\"><tr><td>menu</td></tr></table>"
				+ "<table class=\"footable table\" data-sorting=\"true\" id=\"footable_K\">" + head + "<tbody>" + domesticRows
				+ "</tbody></table><table class=\"footable table\" data-sorting=\"true\" id=\"footable_Z\">" + head + "<tbody>"
				+ foreignRows + "</tbody></table></body></html>").getBytes(StandardCharsets.UTF_8);
	}

	static String indicatorsRow(String number, String isin, String name, String shares, String value, String pe) {
		return "<tr>\n\t\t<td class=\"right\">" + number + "</td>\n\t\t<td class=\"left\">" + isin + "</td><td>" + name
				+ "</td><td class=\"left\">111 <a href=\"javascript:void(0)\" title=\"Banki\">?</a></td><td class=\"right\">" + shares
				+ "</td><td class=\"right\">" + value + "</td><td class=\"center\">2026-09-30</td><td class=\"right\">" + pe
				+ "</td>\n\t</tr>";
	}

	@SafeVarargs
	static byte[] kapPdf(String title, List<List<String>>... pages) {
		PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
		try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
			for (List<List<String>> rows : pages) {
				PDPage page = new PDPage();
				document.addPage(page);
				try (PDPageContentStream content = new PDPageContentStream(document, page)) {
					text(content, font, title, NAME_LEFT, 750);
					text(content, font, "Lp.", 30, 730);
					for (int r = 0; r < rows.size(); r++) {
						float y = 700 - r * 12f;
						List<String> row = rows.get(r);
						for (int column = 0; column < row.size(); column++) {
							String cell = row.get(column);
							if (!cell.isEmpty()) {
								float x = column == 1 ? NAME_LEFT : RIGHT_EDGES[column] - font.getStringWidth(cell) / 1000 * FONT_SIZE;
								text(content, font, cell, x, column == 0 ? y - 1 : y);
							}
						}
					}
				}
			}
			document.save(out);
			return out.toByteArray();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static void text(PDPageContentStream content, PDType1Font font, String text, float x, float y) throws IOException {
		content.beginText();
		content.setFont(font, FONT_SIZE);
		content.newLineAtOffset(x, y);
		content.showText(text);
		content.endText();
	}

	private static void cells(Row row, List<?> values) {
		for (int i = 0; i < values.size(); i++) {
			Object value = values.get(i);
			if (value instanceof Number number) {
				row.createCell(i).setCellValue(number.doubleValue());
			} else if (!"".equals(value)) {
				row.createCell(i).setCellValue((String) value);
			}
		}
	}
}
