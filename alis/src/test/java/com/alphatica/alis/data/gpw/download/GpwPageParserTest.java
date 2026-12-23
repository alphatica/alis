package com.alphatica.alis.data.gpw.download;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GpwPageParserTest {

	private static final String PAGE = """
			<html><body>
			<table class="table footable" data-sorting="true" >
			<thead><tr>
			<th class="left">Nazwa</th>
			<th class="left" data-type="numeric">Data sesji</th>
			<th class="text-right">Kod ISIN</th>
			<th class="text-right">Waluta</th>
			<th class="text-right">Kurs otwarcia</th>
			<th class="text-right">Kurs maksymalny</th>
			<th class="text-right">Kurs minimalny</th>
			<th class="text-right">Kurs zamknięcia</th>
			<th class="text-right">Zmiana kursu %</th>
			<th class="text-right">Wolumen obrotu (w szt.)</th>
			<th class="text-right">Liczba transakcji</th>
			<th class="text-right">Wartość obrotu (w tys.)</th>
			</tr></thead>
			<tbody>
			<tr>
			<td class="left">KGHM</td>
			<td class="left" data-value="20260824">24-08-2026</td>
			<td class="left">PLKGHM000017</td>
			<td class="text-right">PLN</td>
			<td class="text-right">
			    343,0000
			</td>
			<td class="text-right">361,3500</td>
			<td class="text-right">342,4000</td>
			<td class="text-right">358,4000</td>
			<td class="text-right">4,69</td>
			<td class="text-right">761&nbsp;897</td>
			<td class="text-right">18&nbsp;766</td>
			<td class="text-right">269&nbsp;928,56</td>
			</tr>
			</tbody>
			</table>
			</body></html>
			""";

	@Test
	void readsHeadersOfArchivePage() {
		assertEquals(List.of("Nazwa", "Data sesji", "Kod ISIN", "Waluta", "Kurs otwarcia", "Kurs maksymalny", "Kurs minimalny",
						"Kurs zamknięcia", "Zmiana kursu %", "Wolumen obrotu (w szt.)", "Liczba transakcji", "Wartość obrotu (w tys.)"),
				new GpwPageParser().headers(PAGE.getBytes(StandardCharsets.UTF_8)));
	}

	@Test
	void readsCellTextsAsPublished() {
		List<List<String>> rows = new GpwPageParser().cellTexts(PAGE.getBytes(StandardCharsets.UTF_8));

		assertEquals(List.of(List.of("KGHM", "24-08-2026", "PLKGHM000017", "PLN", "343,0000", "361,3500", "342,4000", "358,4000",
				"4,69", "761&nbsp;897", "18&nbsp;766", "269&nbsp;928,56")), rows);
	}

	@Test
	void returnsNoCellsAndNoHeadersForPageWithoutTable() {
		byte[] page = "<html>brak danych</html>".getBytes(StandardCharsets.UTF_8);

		assertEquals(List.of(), new GpwPageParser().cellTexts(page));
		assertEquals(List.of(), new GpwPageParser().headers(page));
	}
}
