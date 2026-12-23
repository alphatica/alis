package com.alphatica.alis.data.gpw.build;

import java.util.List;

/** Adjusted quotes together with a description of what was adjusted. */
record GpwAdjustedSeries(List<GpwQuoteRow> rows, GpwAdjustmentReport report) {
}
