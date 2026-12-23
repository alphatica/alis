package com.alphatica.alis.data.gpw.download;

import java.nio.file.Path;

public record GpwRawProblem(Path file, int line, String text, String reason) {
}
