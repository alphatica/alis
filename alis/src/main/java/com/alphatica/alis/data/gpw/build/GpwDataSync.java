package com.alphatica.alis.data.gpw.build;

import com.alphatica.alis.data.gpw.download.GpwFullDownload;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

final class GpwDataSync {

	private static final Logger LOG = LogManager.getLogger(GpwDataSync.class);
	private static final List<String> MARKET_DIRECTORIES = List.of("stocks", "indices", "indicators");
	private static final int MAX_REMOVED_PERCENT = 10;

	record Result(long written, long unchanged, int removed) {
	}

	private GpwDataSync() {
	}

	static List<String> removed(Path built, Path data) throws IOException {
		List<String> removed = new ArrayList<>();
		for (String directory : MARKET_DIRECTORIES) {
			Path existing = data.resolve(directory);
			if (!Files.isDirectory(existing)) {
				continue;
			}
			try (Stream<Path> files = Files.list(existing)) {
				for (Path file : files.filter(GpwDataSync::isCsv).sorted().toList()) {
					String name = file.getFileName().toString();
					if (!Files.exists(built.resolve(directory).resolve(name))) {
						removed.add(directory + "/" + name);
					}
				}
			}
		}
		return removed;
	}

	static void checkRemoved(Path built, Path data, List<String> removed, PrintStream out) throws IOException {
		List<String> excess = new ArrayList<>();
		for (String directory : MARKET_DIRECTORIES) {
			long count = removed.stream().filter(file -> file.startsWith(directory + "/")).count();
			long existing = count == 0 ? 0 : csvCount(data.resolve(directory));
			if (count * 100 > existing * MAX_REMOVED_PERCENT) {
				excess.add(count + " of " + existing + " files in " + data.resolve(directory));
			}
		}
		if (!excess.isEmpty()) {
			String message = "Build would remove " + String.join(", ", excess) + " (more than " + MAX_REMOVED_PERCENT + "%), " + data
					+ " not changed. If intended, delete " + (excess.size() == 1 ? "this directory" : "these directories") + " and run again";
			GpwFullDownload.deleteRecursively(built);
			out.println(message);
			LOG.error(message);
			throw new IllegalStateException(message);
		}
	}

	private static long csvCount(Path directory) throws IOException {
		try (Stream<Path> files = Files.list(directory)) {
			return files.filter(GpwDataSync::isCsv).count();
		}
	}

	static Result apply(Path built, Path data, List<String> removed) throws IOException {
		List<Path> files;
		try (Stream<Path> paths = Files.walk(built)) {
			files = paths.filter(Files::isRegularFile).sorted().toList();
		}
		List<Boolean> written = GpwParallel.map(files, file -> replaceIfChanged(file, data.resolve(built.relativize(file).toString())));
		for (String file : removed) {
			Files.deleteIfExists(data.resolve(file));
			LOG.info("Removed {}, not produced by the build", data.resolve(file));
		}
		GpwFullDownload.deleteRecursively(built);
		long count = written.stream().filter(Boolean::booleanValue).count();
		return new Result(count, written.size() - count, removed.size());
	}

	private static boolean replaceIfChanged(Path source, Path target) throws IOException {
		if (Files.isRegularFile(target) && Files.mismatch(source, target) == -1L) {
			return false;
		}
		Files.createDirectories(target.getParent());
		try {
			Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (AtomicMoveNotSupportedException e) {
			Path temp = target.resolveSibling(target.getFileName() + ".tmp");
			Files.copy(source, temp, StandardCopyOption.REPLACE_EXISTING);
			Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		}
		return true;
	}

	private static boolean isCsv(Path file) {
		return Files.isRegularFile(file) && file.getFileName().toString().endsWith(GpwCsvWriter.EXTENSION);
	}
}
