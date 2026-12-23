package com.alphatica.alis.data.gpw.download;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static com.alphatica.alis.data.gpw.download.GpwStatisticsTestFiles.indicatorsPage;
import static com.alphatica.alis.data.gpw.download.GpwStatisticsTestFiles.indicatorsRow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GpwIndicatorsPageTest {

	@Test
	void shouldReadDomesticAndForeignRowsAsShownOnThePage() throws IOException {
		byte[] page = indicatorsPage(indicatorsRow("1", "PLPKO0000016", "PKOBP", "1&nbsp;250&nbsp;000&nbsp;000", "133&nbsp;825,00", "12,20"),
				indicatorsRow("1", "ES0105375002", "AMREST", "219 554 183", "1&nbsp;888,17", "x"));

		GpwIndicatorsPage.Table table = GpwIndicatorsPage.parse(page);

		assertEquals(List.of("Lp", "Kod", "Nazwa", "Sektor", "Liczba wyemitowanych akcji", "Wartość rynkowa (mln zł)",
				"Raport finansowy Data", "C/Z"), table.header());
		assertEquals(List.of(
				List.of("1", "PLPKO0000016", "PKOBP", "111 ?", "1 250 000 000", "133 825,00", "2026-09-30", "12,20"),
				List.of("1", "ES0105375002", "AMREST", "111 ?", "219 554 183", "1 888,17", "2026-09-30", "x")), table.rows());
	}

	@Test
	void shouldDecodeEntities() {
		assertEquals("A&B <x> \"y\" 'z'", GpwIndicatorsPage.text("A&amp;B &lt;x&gt; &quot;y&quot; &#39;z&#39;"));
	}

	@Test
	void shouldRejectPageWithoutTable() {
		assertThrows(IOException.class, () -> GpwIndicatorsPage.parse("<html></html>".getBytes(StandardCharsets.UTF_8)));
	}
}
