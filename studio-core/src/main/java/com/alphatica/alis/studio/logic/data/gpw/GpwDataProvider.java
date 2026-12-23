package com.alphatica.alis.studio.logic.data.gpw;

import com.alphatica.alis.data.gpw.load.GpwLoadResult;
import com.alphatica.alis.data.gpw.load.GpwLoader;
import com.alphatica.alis.data.loader.DataProcessingException;

import java.nio.file.Path;

import static com.alphatica.alis.data.loader.DataProcessingException.Reason.LOAD_FAILED;
import static com.alphatica.alis.data.loader.DataProcessingException.Reason.NO_DATA;
import static com.alphatica.alis.data.market.MarketFilters.ALL;
import static com.alphatica.alis.studio.Constants.STUDIO_WORK_DIR;

public final class GpwDataProvider {

	public static final Path DEFAULT_DIRECTORY = Path.of(System.getProperty("user.home"), STUDIO_WORK_DIR, "gpw");

	private GpwDataProvider() {
	}

	public static GpwLoadResult load() {
		return load(DEFAULT_DIRECTORY);
	}

	@SuppressWarnings("java:S2142")
	public static GpwLoadResult load(Path directory) {
		GpwLoadResult result;
		try {
			result = GpwLoader.load(directory);
		} catch (Exception e) {
			throw new DataProcessingException(LOAD_FAILED, e);
		}
		if (result.data().listMarkets(ALL).isEmpty()) {
			throw new DataProcessingException(NO_DATA);
		}
		return result;
	}
}
