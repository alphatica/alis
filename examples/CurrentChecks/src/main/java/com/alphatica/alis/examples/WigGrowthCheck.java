package com.alphatica.alis.examples;

import com.alphatica.alis.data.gpw.load.GpwLoader;
import com.alphatica.alis.data.market.Market;
import com.alphatica.alis.data.market.MarketData;
import com.alphatica.alis.data.market.MarketName;
import com.alphatica.alis.data.time.Time;
import com.alphatica.alis.data.time.TimeMarketData;
import com.alphatica.alis.indicators.oscillators.WilliamsR;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.ExecutionException;

import static com.alphatica.alis.data.layer.Layer.CLOSE;

public class WigGrowthCheck {
	private static final String WORK_DIR = System.getProperty("user.home") + File.separator + "Alphatica" + File.separator + "gpw";

	public static void main(String[] args) throws IOException, ExecutionException, InterruptedException {
		MarketData gpwData = GpwLoader.load(Path.of(WORK_DIR)).data();
		wig(gpwData);
	}

	@SuppressWarnings("java:S106") // Suppress warning about 'System.out.println'
	private static void wig(MarketData gpwData) {
		Market wig = gpwData.getMarket(new MarketName("wig"));
		TimeMarketData data = wig.getAtOrNext(new Time(1998_09_08));
		WilliamsR williamsR = new WilliamsR(250);
		final int length = 250;
		int remainingSessions = 0;
		double firstValue = 0;
		boolean mute = false;
		while (data != null) {
			if (data.getLayer(CLOSE).size() <= 250) {
				data = wig.getAtOrNext(data.getTime().next());
				continue;
			}
			double now = data.getData(CLOSE, 0);
			double five = data.getData(CLOSE, 5);
			if (now / five > 1.05 && williamsR.calculate(data) > 0.8 && !mute && remainingSessions <= 0) {
				System.out.print(data.getTime() + " ");
				firstValue = now;
				remainingSessions = length;
				mute = true;
			}
			if (williamsR.calculate(data) < 0.8) {
				mute = false;
			}
			remainingSessions--;
			if (remainingSessions == 0) {
				double change = (now / firstValue - 1) * 100;
				System.out.printf("Change: %.0f%%%n", change);
			}
			data = wig.getAtOrNext(data.getTime().next());
		}
	}
}
