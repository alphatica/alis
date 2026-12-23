package com.alphatica.alis.data.gpw.build;

import java.util.ArrayList;
import java.util.List;
import java.util.NavigableSet;
import java.util.TreeSet;

/**
 * Adjusts historical prices for splits, dividends and rights issues.
 * <p>
 * gpw.pl publishes the session change in percent against its own reference price, which already
 * accounts for corporate actions. Whenever that change does not match the previous close, the
 * quotient tells exactly how much older prices have to be scaled: every earlier price is multiplied
 * by the factor and every earlier volume divided by it, so turnover stays untouched.
 * <p>
 * The reported change is only trustworthy from 2001 on. Earlier, during single fixing trading and
 * especially in 2000, it is computed against something else and disagrees with the previous close
 * on most sessions - for KGHM 209 out of 250 sessions in 2000 alone. Adjusting on those would
 * destroy the series, so a mismatch is only accepted when neighbouring sessions do agree.
 */
class GpwPriceAdjuster {

	/** Reported change is rounded to 0.01 pp, so tiny differences are rounding, not corporate actions. */
	private static final double TOLERANCE = 0.002;
	/** Half a trading year on each side - long enough to tell a broken era from a corporate action. */
	private static final int WINDOW = 125;
	static final int MIN_CHECKED = 60;
	private static final double MIN_AGREEMENT = 0.98;
	/** A reverse split is the only action that raises older prices, and it does so by a whole multiple. */
	private static final double SPLIT_TOLERANCE = 0.02;

	private final List<GpwQuoteRow> rows;
	private final double[] factors;
	private final boolean[] agrees;
	private final boolean[] known;

	public GpwPriceAdjuster(List<GpwQuoteRow> rows) {
		this(rows, new TreeSet<>(rows.stream().map(GpwQuoteRow::time).toList()));
	}

	public GpwPriceAdjuster(List<GpwQuoteRow> rows, NavigableSet<Integer> sessions) {
		this.rows = rows;
		this.factors = new double[rows.size()];
		this.agrees = new boolean[rows.size()];
		this.known = new boolean[rows.size()];
		computeFactors(sessions);
	}

	public GpwAdjustedSeries adjust() {
		boolean[] accepted = acceptedAdjustments();
		double[] scales = scales(accepted);
		List<GpwQuoteRow> adjusted = new ArrayList<>(rows.size());
		for (int i = 0; i < rows.size(); i++) {
			adjusted.add(scale(rows.get(i), scales[i]));
		}
		return new GpwAdjustedSeries(adjusted, report(accepted));
	}

	private void computeFactors(NavigableSet<Integer> sessions) {
		for (int i = 0; i < rows.size(); i++) {
			factors[i] = 1.0;
			agrees[i] = true;
			known[i] = i == 0 || sessions.subSet(rows.get(i - 1).time(), false, rows.get(i).time(), false).isEmpty();
			if (!known[i] || i == 0) {
				continue;
			}
			double previousClose = rows.get(i - 1).close();
			double reference = rows.get(i).close() / (1.0 + rows.get(i).changePercent() / 100.0);
			if (previousClose > 0 && reference > 0) {
				factors[i] = reference / previousClose;
				agrees[i] = Math.abs(factors[i] - 1.0) <= TOLERANCE;
			}
		}
	}

	private boolean[] acceptedAdjustments() {
		boolean[] accepted = new boolean[rows.size()];
		for (int i = 1; i < rows.size(); i++) {
			accepted[i] = known[i] && !agrees[i] && isPlausibleAction(factors[i]) && isNeighbourhoodReliable(i);
		}
		return accepted;
	}

	/**
	 * Dividends, splits and rights issues all scale older prices down. Values above one only make
	 * sense for a reverse split, which multiplies the price by a whole number.
	 */
	private static boolean isPlausibleAction(double factor) {
		if (factor < 1.0) {
			return true;
		}
		long multiple = Math.round(factor);
		// Relative tolerance: a 1:21 merge shows up as 21.03 because the prices are rounded.
		return multiple >= 2 && Math.abs(factor / multiple - 1.0) < SPLIT_TOLERANCE;
	}

	private boolean isNeighbourhoodReliable(int index) {
		int[] neighbourhood = neighbourhood(index);
		return neighbourhood[0] >= MIN_CHECKED && agreesEnough(neighbourhood);
	}

	private boolean isPending(int index) {
		int[] neighbourhood = neighbourhood(index);
		return neighbourhood[0] < MIN_CHECKED && (neighbourhood[0] == 0 || agreesEnough(neighbourhood));
	}

	private int[] neighbourhood(int index) {
		int from = Math.max(1, index - WINDOW);
		int to = Math.min(rows.size() - 1, index + WINDOW);
		int checked = 0;
		int agreeing = 0;
		for (int i = from; i <= to; i++) {
			if (i != index && known[i]) {
				checked++;
				agreeing += agrees[i] ? 1 : 0;
			}
		}
		return new int[]{checked, agreeing};
	}

	private static boolean agreesEnough(int[] neighbourhood) {
		return (double) neighbourhood[1] / neighbourhood[0] >= MIN_AGREEMENT;
	}

	/** Scale of every row: the product of all accepted factors that happen after it. */
	private double[] scales(boolean[] accepted) {
		double[] scales = new double[rows.size()];
		double cumulative = 1.0;
		for (int i = rows.size() - 1; i >= 0; i--) {
			scales[i] = cumulative;
			if (accepted[i]) {
				cumulative *= factors[i];
			}
		}
		return scales;
	}

	private static GpwQuoteRow scale(GpwQuoteRow row, double scale) {
		if (scale == 1.0) {
			return row;
		}
		return row.withPrices(
				row.open() * scale,
				row.high() * scale,
				row.low() * scale,
				row.close() * scale,
				row.volume() / scale);
	}

	private GpwAdjustmentReport report(boolean[] accepted) {
		List<GpwPriceEvent> applied = new ArrayList<>();
		List<GpwAdjustmentReport.Pending> pending = new ArrayList<>();
		int ignored = 0;
		for (int i = 1; i < rows.size(); i++) {
			GpwQuoteRow row = rows.get(i);
			if (accepted[i]) {
				applied.add(new GpwPriceEvent(row.time(), row.isin(), factors[i], rows.get(i - 1).close(),
						row.close() / (1.0 + row.changePercent() / 100.0)));
			} else if (!agrees[i]) {
				ignored++;
				if (known[i] && isPlausibleAction(factors[i]) && isPending(i)) {
					pending.add(new GpwAdjustmentReport.Pending(row.time(), row.isin(), factors[i], neighbourhood(i)[0]));
				}
			}
		}
		return new GpwAdjustmentReport(applied.size(), ignored, applied, pending);
	}
}
