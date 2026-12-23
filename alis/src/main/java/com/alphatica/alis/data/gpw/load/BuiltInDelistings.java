package com.alphatica.alis.data.gpw.load;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.CharacterCodingException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

public final class BuiltInDelistings {

	private static final Logger LOG = LogManager.getLogger(BuiltInDelistings.class);

	private BuiltInDelistings() {
	}

	public static void addMissing(Path gpwDirectory, PrintStream out) throws IOException {
		Path file = gpwDirectory.resolve(DelistingLoader.DELISTED_FILE);
		boolean exists = Files.exists(file);
		List<String> lines = exists ? readLines(file) : List.of();
		List<String> merged = merge(lines, builtIn());
		int added = keys(merged).size() - keys(lines).size();
		if (exists && added == 0) {
			return;
		}
		write(file, merged);
		String message = exists ? "Added " + added + " built-in " + delistings(added) + " to " + file
				: "Created " + file + " with " + added + " built-in " + delistings(added);
		out.println(message);
		LOG.info(message);
	}

	static List<String> builtIn() {
		try (InputStream stream = BuiltInDelistings.class.getResourceAsStream(DelistingLoader.DELISTED_FILE)) {
			if (stream == null) {
				throw new IllegalStateException("No built-in " + DelistingLoader.DELISTED_FILE);
			}
			return new String(stream.readAllBytes(), UTF_8).lines().toList();
		} catch (IOException e) {
			throw new IllegalStateException("Invalid built-in " + DelistingLoader.DELISTED_FILE + ": " + e.getMessage(), e);
		}
	}

	static List<String> merge(List<String> lines, List<String> builtIn) {
		if (lines.isEmpty()) {
			return builtIn;
		}
		Set<Key> present = keys(lines);
		List<String> merged = new ArrayList<>(lines);
		for (int index = 1; index < builtIn.size(); index++) {
			String line = builtIn.get(index);
			Optional<Key> key = key(line);
			if (key.isPresent() && present.add(key.get())) {
				merged.add(insertionIndex(merged, key.get().date()), line);
			}
		}
		return merged;
	}

	private static int insertionIndex(List<String> lines, int date) {
		for (int index = 1; index < lines.size(); index++) {
			Optional<Key> key = key(lines.get(index));
			if (key.isPresent() && key.get().date() > date) {
				return index;
			}
		}
		return lines.size();
	}

	private static Set<Key> keys(List<String> lines) {
		Set<Key> keys = new HashSet<>();
		for (int index = 1; index < lines.size(); index++) {
			key(lines.get(index)).ifPresent(keys::add);
		}
		return keys;
	}

	private static Optional<Key> key(String line) {
		String[] fields = DelistingLoader.withoutComment(line).split(",", -1);
		if (fields.length < 2 || fields[1].isBlank()) {
			return Optional.empty();
		}
		try {
			return Optional.of(new Key(Integer.parseInt(fields[0].trim()), fields[1].trim()));
		} catch (NumberFormatException e) {
			return Optional.empty();
		}
	}

	private static String delistings(int count) {
		return count == 1 ? "delisting" : "delistings";
	}

	private static List<String> readLines(Path file) throws IOException {
		try {
			return Files.readAllLines(file, UTF_8);
		} catch (CharacterCodingException e) {
			throw new IOException(file + ": not a UTF-8 text file", e);
		}
	}

	private static void write(Path file, List<String> lines) throws IOException {
		try {
			Path parent = file.toAbsolutePath().getParent();
			Files.createDirectories(parent);
			Path temporary = parent.resolve(file.getFileName() + ".tmp");
			Files.write(temporary, lines, UTF_8);
			try {
				Files.move(temporary, file, REPLACE_EXISTING, ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(temporary, file, REPLACE_EXISTING);
			}
		} catch (IOException e) {
			throw new IOException("Unable to write delistings to " + file + ": " + e.getMessage(), e);
		}
	}

	private record Key(int date, String ticker) {
	}
}
