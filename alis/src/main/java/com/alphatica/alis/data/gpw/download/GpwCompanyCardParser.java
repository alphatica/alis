package com.alphatica.alis.data.gpw.download;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class GpwCompanyCardParser {

	private static final Pattern NAME = field("Nazwa");
	private static final Pattern TICKER = field("Skrót");
	private static final Pattern LISTED_SINCE = field("Na giełdzie od");

	private GpwCompanyCardParser() {
	}

	public static Optional<GpwCompanyCard> parse(byte[] card) {
		String text = new String(card, StandardCharsets.UTF_8);
		String ticker = value(TICKER, text);
		if (ticker.isEmpty()) {
			return Optional.empty();
		}
		return Optional.of(new GpwCompanyCard(value(NAME, text), ticker, value(LISTED_SINCE, text)));
	}

	private static Pattern field(String label) {
		return Pattern.compile("<th>\\s*" + Pattern.quote(label + ":") + "\\s*</th>\\s*<td[^>]*>(.*?)</td>", Pattern.DOTALL);
	}

	private static String value(Pattern pattern, String text) {
		Matcher matcher = pattern.matcher(text);
		return matcher.find() ? matcher.group(1).strip() : "";
	}
}
