package com.alphatica.alis.data.gpw.build;

record GpwPriceEvent(int time, String isin, double factor, double previousClose, double reference) {
}
