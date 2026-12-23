package com.alphatica.alis.studio.web;

import com.alphatica.alis.studio.logic.table.Column;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class TableTest {

	private static final Object[] SHORT = {"a", 1.5, null};
	private static final Object[] LONG_TEXT = {"long text", -2.0, 20261216};
	private static final Object[] BIG_NUMBER = {"bb", 12345.25, null};

	private static final Table TABLE = new Table(List.of(Column.text("Name"), Column.number("Value", 2), Column.date("Date")),
			List.of(SHORT, LONG_TEXT, BIG_NUMBER), "empty");

	@Test
	void shouldSendWidestRowOfWholeTableWithEveryPage() {
		Table.TablePage page = TABLE.page(2, 1);

		assertEquals(1, page.rows().size());
		assertSame(LONG_TEXT, page.widest().get(0));
		assertSame(BIG_NUMBER, page.widest().get(1));
		assertSame(LONG_TEXT, page.widest().get(2));
	}

	@Test
	void shouldHaveNoWidestRowsInEmptyTable() {
		Table empty = new Table(List.of(Column.text("Name")), List.of(), "empty");

		assertEquals(Collections.singletonList(null), empty.page(0, 10).widest());
	}
}
