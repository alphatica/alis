package com.alphatica.alis.data.gpw.download;

public class GpwNotRespondingException extends RuntimeException {

	GpwNotRespondingException(String message, Throwable cause) {
		super(message, cause);
	}
}
