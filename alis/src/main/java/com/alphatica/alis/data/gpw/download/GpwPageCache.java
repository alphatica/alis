package com.alphatica.alis.data.gpw.download;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Gzipped store of raw pages downloaded from gpw.pl, so that quotes can be rebuilt
 * without downloading anything again.
 */
class GpwPageCache {

	private static final String PAGE_SUFFIX = ".html.gz";

	private final Path root;

	public GpwPageCache(Path root) {
		this.root = root;
	}

	public Path getRoot() {
		return root;
	}

	public boolean contains(String key) {
		return Files.isRegularFile(pathOf(key));
	}

	public byte[] read(String key) throws IOException {
		try (InputStream in = new GZIPInputStream(Files.newInputStream(pathOf(key)))) {
			ByteArrayOutputStream buffer = new ByteArrayOutputStream(1 << 16);
			in.transferTo(buffer);
			return buffer.toByteArray();
		}
	}

	public void write(String key, byte[] content) throws IOException {
		Path target = pathOf(key);
		Files.createDirectories(target.getParent());
		Path temp = target.resolveSibling(target.getFileName() + ".tmp");
		try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(temp))) {
			out.write(content);
		}
		Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
	}

	public List<GpwInstrumentName> instrumentNames(GpwInstrumentType type) throws IOException {
		Path instruments = root.resolve(type.getCode()).resolve("instrument");
		if (!Files.isDirectory(instruments)) {
			return List.of();
		}
		try (Stream<Path> files = Files.list(instruments)) {
			return files.map(path -> path.getFileName().toString())
					.filter(file -> file.endsWith(PAGE_SUFFIX))
					.map(file -> new GpwInstrumentName(file.substring(0, file.length() - PAGE_SUFFIX.length())))
					.sorted()
					.toList();
		}
	}

	public static Path latest(Path directory) throws IOException {
		try (Stream<Path> directories = Files.list(directory)) {
			return directories.filter(Files::isDirectory)
					.filter(path -> path.getFileName().toString().startsWith("cache_full_"))
					.max(Comparator.comparing(path -> path.getFileName().toString()))
					.orElseThrow(() -> new IOException("No cache_full_* directory in " + directory));
		}
	}

	public static String instrumentKey(GpwInstrumentType type, GpwInstrumentName name) {
		return type.getCode() + "/instrument/" + name.encoded() + ".html";
	}

	public static String dayKey(GpwInstrumentType type, String isoDate) {
		return type.getCode() + "/day/" + isoDate + ".html";
	}

	public static String instrumentListKey(GpwInstrumentType type) {
		return type.getCode() + "/instruments.txt";
	}

	private Path pathOf(String key) {
		return root.resolve(key + ".gz");
	}
}
