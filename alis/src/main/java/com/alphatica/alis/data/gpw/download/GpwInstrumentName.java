package com.alphatica.alis.data.gpw.download;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * Instrument name exactly as gpw.pl returns it, kept percent-encoded.
 * <p>
 * Names must be sent back to the site byte-for-byte: seven of them are mojibake
 * (cp1250 bytes served as UTF-8, e.g. 'GORA?D?E'), and sending the same characters
 * in a different encoding returns a different - sometimes wrong - set of quotes.
 * Percent-encoding keeps the original bytes intact and is also safe as a file name.
 */
public record GpwInstrumentName(String encoded) implements Comparable<GpwInstrumentName> {

	private static final List<String> EDGE_SPACES = List.of("%20", "%C2%A0");

	static GpwInstrumentName ofBytes(byte[] raw) {
		StringBuilder builder = new StringBuilder(raw.length * 3);
		for (byte b : raw) {
			appendByte(builder, b);
		}
		return new GpwInstrumentName(builder.toString());
	}

	byte[] toBytes() {
		byte[] bytes = new byte[encoded.length()];
		int length = 0;
		int index = 0;
		while (index < encoded.length()) {
			char c = encoded.charAt(index);
			if (c == '%') {
				bytes[length++] = (byte) Integer.parseInt(encoded.substring(index + 1, index + 3), 16);
				index += 3;
			} else {
				bytes[length++] = (byte) c;
				index++;
			}
		}
		byte[] result = new byte[length];
		System.arraycopy(bytes, 0, result, 0, length);
		return result;
	}

	/** Human readable form, best effort - broken bytes become replacement characters. */
	public String display() {
		return new String(toBytes(), StandardCharsets.UTF_8);
	}

	public GpwInstrumentName trimmed() {
		int from = 0;
		int to = encoded.length();
		boolean cut = true;
		while (cut) {
			cut = false;
			for (String space : EDGE_SPACES) {
				if (to - from >= space.length() && encoded.startsWith(space, from)) {
					from += space.length();
					cut = true;
				}
				if (to - from >= space.length() && encoded.startsWith(space, to - space.length())) {
					to -= space.length();
					cut = true;
				}
			}
		}
		return from == 0 && to == encoded.length() ? this : new GpwInstrumentName(encoded.substring(from, to));
	}

	public boolean isSameName(GpwInstrumentName other) {
		return comparisonKey().equals(other.comparisonKey());
	}

	public static boolean isSameName(String encoded, String otherEncoded) {
		return encoded != null && otherEncoded != null && new GpwInstrumentName(encoded).isSameName(new GpwInstrumentName(otherEncoded));
	}

	private String comparisonKey() {
		GpwInstrumentName name = trimmed();
		try {
			return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(name.toBytes())).toString().toUpperCase(Locale.ROOT);
		} catch (CharacterCodingException e) {
			return name.encoded.toUpperCase(Locale.ROOT);
		}
	}

	@Override
	public int compareTo(GpwInstrumentName other) {
		return encoded.compareTo(other.encoded);
	}

	@Override
	public String toString() {
		return encoded;
	}

	private static void appendByte(StringBuilder builder, byte b) {
		int value = b & 0xFF;
		if (isSafe(value)) {
			builder.append((char) value);
		} else {
			builder.append('%').append(String.format("%02X", value));
		}
	}

	private static boolean isSafe(int value) {
		return (value >= 'A' && value <= 'Z')
				|| (value >= 'a' && value <= 'z')
				|| (value >= '0' && value <= '9')
				|| value == '.' || value == '-' || value == '_';
	}
}
