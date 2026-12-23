package com.alphatica.alis.data.gpw.build;

import com.alphatica.alis.data.gpw.download.GpwRawFiles;
import com.alphatica.alis.data.gpw.download.GpwRawProblem;
import com.alphatica.alis.data.gpw.download.GpwRawRow;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;

final class GpwRawSeriesFiles {

	private GpwRawSeriesFiles() {
	}

	static List<GpwRawRow> read(Path directory, List<GpwRawProblem> problems, Predicate<GpwRawRow> keep) throws IOException {
		if (!Files.isDirectory(directory)) {
			return List.of();
		}
		List<Path> files;
		try (Stream<Path> paths = Files.list(directory)) {
			files = paths.filter(path -> path.toString().endsWith(GpwRawFiles.EXTENSION)).sorted().toList();
		}
		List<RawFile> read = GpwParallel.map(files, file -> {
			List<GpwRawProblem> fileProblems = new ArrayList<>();
			return new RawFile(GpwRawFiles.read(file, fileProblems).stream().filter(keep).toList(), fileProblems);
		});
		List<GpwRawRow> rows = new ArrayList<>();
		for (RawFile file : read) {
			problems.addAll(file.problems());
			rows.addAll(file.rows());
		}
		return rows;
	}

	private record RawFile(List<GpwRawRow> rows, List<GpwRawProblem> problems) {
	}
}
