package com.alphatica.alis.studio.logic.data.gpw;

import com.alphatica.alis.data.gpw.load.GpwEvent;
import com.alphatica.alis.data.gpw.load.GpwLoadResult;
import com.alphatica.alis.data.loader.DataProcessingException;
import com.alphatica.alis.data.market.MarketName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static com.alphatica.alis.data.loader.DataProcessingException.Reason.LOAD_FAILED;
import static com.alphatica.alis.data.loader.DataProcessingException.Reason.NO_DATA;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GpwDataProviderTest {

	@Test
	void shouldLoadDataWithProblemsFromProvidedDirectory(@TempDir Path directory) throws IOException {
		Path stocks = Files.createDirectories(directory.resolve("data").resolve("stocks"));
		Files.writeString(stocks.resolve("abc.csv"), "time,open,high,low,close,volume\n20260717,10.0,12.0,9.0,11.0,100\n");

		GpwLoadResult result = GpwDataProvider.load(directory);

		assertNotNull(result.data().getMarket(new MarketName("abc")));
		assertEquals(List.of("instruments.csv not found, every file is loaded as one segment"),
				result.problems().stream().map(GpwEvent::description).toList());
	}

	@Test
	void shouldReportMissingData(@TempDir Path directory) throws IOException {
		Files.createDirectories(directory.resolve("data").resolve("stocks"));

		DataProcessingException exception = assertThrows(DataProcessingException.class, () -> GpwDataProvider.load(directory));

		assertEquals(NO_DATA, exception.getReason());
	}

	@Test
	void shouldReportUnreadableData(@TempDir Path directory) throws IOException {
		Path stocks = Files.createDirectories(directory.resolve("data").resolve("stocks"));
		Files.writeString(stocks.resolve("abc.csv"), "time,open,high,low,close,volume\n20260717,10.0,12.0,9.0,11.0,100\n"
				+ "20260716,10.0,12.0,9.0,11.0,100\n");

		DataProcessingException exception = assertThrows(DataProcessingException.class, () -> GpwDataProvider.load(directory));

		assertEquals(LOAD_FAILED, exception.getReason());
	}
}
