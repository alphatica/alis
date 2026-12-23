package com.alphatica.alis.data.gpw.download;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the list of every instrument ever quoted in a given category.
 * <p>
 * The archive page only offers instruments traded on a selected day, but the very same
 * ajax endpoint returns all instruments of a category - including delisted ones - when
 * the date is left empty.
 */
final class GpwInstrumentListLoader {

	static final String URL = "https://www.gpw.pl/ajaxindex.php";
	static final String FORM = "action=GPWQuotationsArchive&start=ajaxInstrument&type=%s&date=";
	private static final Pattern OPTION_VALUE = Pattern.compile("value=\"([^\"]*)\"");

	private GpwInstrumentListLoader() {
	}

	static List<GpwInstrumentName> parse(byte[] page) {
		String text = new String(page, StandardCharsets.ISO_8859_1);
		List<GpwInstrumentName> names = new ArrayList<>();
		Matcher matcher = OPTION_VALUE.matcher(text);
		while (matcher.find()) {
			String value = matcher.group(1);
			if (!value.isEmpty()) {
				names.add(GpwInstrumentName.ofBytes(value.getBytes(StandardCharsets.ISO_8859_1)));
			}
		}
		return names;
	}

	static byte[] join(List<GpwInstrumentName> names) {
		StringBuilder builder = new StringBuilder();
		for (GpwInstrumentName name : names) {
			builder.append(name.encoded()).append('\n');
		}
		return builder.toString().getBytes(StandardCharsets.US_ASCII);
	}

	static List<GpwInstrumentName> split(byte[] cached) {
		List<GpwInstrumentName> names = new ArrayList<>();
		for (String line : new String(cached, StandardCharsets.US_ASCII).split("\n")) {
			if (!line.isBlank()) {
				names.add(new GpwInstrumentName(line.trim()));
			}
		}
		return names;
	}
}
