package com.alphatica.alis.data.gpw.build;

import com.alphatica.alis.data.gpw.download.GpwInstrumentName;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;

/**
 * Turns an instrument name into a file name.
 * <p>
 * Seven names come from gpw.pl as cp1250 bytes served as UTF-8; they are repaired first, so that
 * 'GORAZDZE' does not end up as a row of replacement characters. Diacritics are then stripped and
 * everything that is not a letter or a digit becomes an underscore, e.g. 'BIG 2' -> 'big_2'.
 */
final class GpwSymbol {

	private GpwSymbol() {
	}

	static String fileName(GpwInstrumentName name) {
		return safe(repairEncoding(name.display()));
	}

	static String safe(String text) {
		String ascii = stripDiacritics(text);
		return ascii.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_|_$", "");
	}

	/** cp1250 bytes wrapped into UTF-8 decode into Latin-1 range characters - map them back. */
	private static String repairEncoding(String text) {
		if (text.chars().allMatch(c -> c < 128) || text.chars().anyMatch(c -> c > 0xFF)) {
			return text;
		}
		byte[] bytes = text.getBytes(StandardCharsets.ISO_8859_1);
		return new String(bytes, java.nio.charset.Charset.forName("windows-1250"));
	}

	private static String stripDiacritics(String text) {
		String decomposed = Normalizer.normalize(text.replace('ł', 'l').replace('Ł', 'L'), Normalizer.Form.NFD);
		return decomposed.replaceAll("\\p{M}", "");
	}
}
