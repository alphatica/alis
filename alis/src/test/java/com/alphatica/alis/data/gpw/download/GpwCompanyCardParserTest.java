package com.alphatica.alis.data.gpw.download;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GpwCompanyCardParserTest {

	private static final String CARD = """
			<div class="col-md-6">
				<table class="footable table">
					<tr>
						<th>Nazwa:</th>
						<td>PKOBP</td>
					</tr>
					<tr>
						<th>Skrót:</th>
						<td>PKO</td>
					</tr>
					<tr>
						<th>Nazwa pełna:</th>
						<td>POWSZECHNA KASA OSZCZĘDNOŚCI BANK POLSKI SPÓŁKA AKCYJNA</td>
					</tr>
				</table>
				<table class="footable table" data-sorting="true">
					<tr>
						<th>Na giełdzie od:</th>
						<td >11.2004</td>
					</tr>
				</table>
			</div>
			""";

	@Test
	void shouldReadNameTickerAndListingMonth() {
		assertEquals(Optional.of(new GpwCompanyCard("PKOBP", "PKO", "11.2004")), parse(CARD));
	}

	@Test
	void shouldTreatEmptyResponseAsNotListed() {
		assertEquals(Optional.empty(), parse("\r\n\r\n\r\n\r\n"));
	}

	@Test
	void shouldTreatCardWithoutTickerAsNotListed() {
		assertEquals(Optional.empty(), parse(CARD.replace("<td>PKO</td>", "<td> </td>")));
	}

	private static Optional<GpwCompanyCard> parse(String html) {
		return GpwCompanyCardParser.parse(html.getBytes(StandardCharsets.UTF_8));
	}
}
