package com.alphatica.alis.data.layer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LayerTest {

	@Test
	void shouldAppendVolumeWithoutChangingExistingLayerIndexes() {
		assertEquals(0, Layer.OPEN.getIndex());
		assertEquals(1, Layer.HIGH.getIndex());
		assertEquals(2, Layer.LOW.getIndex());
		assertEquals(3, Layer.CLOSE.getIndex());
		assertEquals(4, Layer.VOLUME.getIndex());
		assertEquals(5, Layer.TURNOVER.getIndex());
		assertEquals(6, Layer.PE.getIndex());
		assertEquals(7, Layer.PB.getIndex());
		assertEquals(8, Layer.MV.getIndex());
	}
}
