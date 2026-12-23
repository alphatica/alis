package com.alphatica.alis.data.gpw.download;

import java.io.IOException;

interface GpwHttp {

	byte[] get(String url) throws IOException;

	byte[] post(String url, String form) throws IOException;
}
