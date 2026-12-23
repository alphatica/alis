package com.alphatica.alis.data.gpw.load;

import com.alphatica.alis.data.time.Time;

public record GpwTransaction(String ticker, Time time, boolean buy, double price, double quantity, String row) {
}
