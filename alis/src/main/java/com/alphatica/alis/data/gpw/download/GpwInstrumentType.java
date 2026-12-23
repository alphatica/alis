package com.alphatica.alis.data.gpw.download;

import java.util.Arrays;

/**
 * Instrument categories used by the 'type' parameter of gpw.pl archive pages.
 * Codes are taken from the type selector on https://www.gpw.pl/archiwum-notowan
 */
enum GpwInstrumentType {
	STOCK("10", "akcje"),
	INDEX("1", "indeksy"),
	TREASURY_BOND("13", "obligacje skarbowe"),
	RIGHT("17", "prawa poboru"),
	PDA("37", "prawa do akcji"),
	INVESTMENT_CERTIFICATE("48", "certyfikaty inwestycyjne"),
	INDEX_UNIT("54", "jednostka indeksowa"),
	ETF("241", "ETF"),
	IPO("301", "IPO / przydzial akcji"),
	BANK_SECURITY("537", "bankowe papiery wartosciowe"),
	ETC("560", "ETC"),
	ETN("561", "ETN"),
	FUTURE("35", "kontrakty terminowe"),
	WARRANT("53", "warranty"),
	OPTION("66", "opcje"),
	STRUCTURED("161", "produkty strukturyzowane");

	private final String code;
	private final String label;

	GpwInstrumentType(String code, String label) {
		this.code = code;
		this.label = label;
	}

	public String getCode() {
		return code;
	}

	public String getLabel() {
		return label;
	}

	public static GpwInstrumentType byCode(String code) {
		return Arrays.stream(values())
				.filter(type -> type.code.equals(code))
				.findFirst()
				.orElseThrow(() -> new IllegalArgumentException("Unknown instrument type: " + code));
	}
}
