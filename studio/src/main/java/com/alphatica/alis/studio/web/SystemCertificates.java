package com.alphatica.alis.studio.web;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

final class SystemCertificates {

	private static final Logger LOG = LogManager.getLogger(SystemCertificates.class);
	static final List<Path> LINUX_FILES = List.of(Path.of("/etc/ssl/certs/ca-certificates.crt"),
			Path.of("/etc/pki/tls/certs/ca-bundle.crt"), Path.of("/etc/ssl/ca-bundle.pem"), Path.of("/etc/ssl/cert.pem"));
	private static final String WINDOWS_STORE = "Windows-ROOT";

	private SystemCertificates() {
	}

	static void install() {
		try {
			boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
			SSLContext context = SSLContext.getInstance("TLS");
			context.init(null, new TrustManager[]{trustManager(windows ? windows() : linux(LINUX_FILES))}, null);
			SSLContext.setDefault(context);
		} catch (GeneralSecurityException | IOException e) {
			LOG.error("System certificates not used, only the list built into Java", e);
		}
	}

	static List<X509Certificate> linux(List<Path> files) throws GeneralSecurityException, IOException {
		for (Path file : files) {
			if (Files.isRegularFile(file)) {
				List<X509Certificate> certificates = read(file);
				LOG.info("{} system certificates from {}", certificates.size(), file);
				return certificates;
			}
		}
		LOG.warn("No system certificates in {}, only the list built into Java", files);
		return List.of();
	}

	static List<X509Certificate> read(Path file) throws GeneralSecurityException, IOException {
		try (InputStream in = new BufferedInputStream(Files.newInputStream(file))) {
			return CertificateFactory.getInstance("X.509").generateCertificates(in).stream()
					.filter(X509Certificate.class::isInstance)
					.map(X509Certificate.class::cast)
					.toList();
		}
	}

	private static List<X509Certificate> windows() throws GeneralSecurityException, IOException {
		KeyStore store = KeyStore.getInstance(WINDOWS_STORE);
		store.load(null, null);
		List<X509Certificate> certificates = new ArrayList<>();
		for (String alias : Collections.list(store.aliases())) {
			if (store.getCertificate(alias) instanceof X509Certificate certificate) {
				certificates.add(certificate);
			}
		}
		LOG.info("{} system certificates from {}", certificates.size(), WINDOWS_STORE);
		return certificates;
	}

	static X509TrustManager trustManager(List<X509Certificate> system) throws GeneralSecurityException, IOException {
		KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
		store.load(null, null);
		X509Certificate[] java = trustManager((KeyStore) null).getAcceptedIssuers();
		for (int i = 0; i < java.length; i++) {
			store.setCertificateEntry("java-" + i, java[i]);
		}
		for (int i = 0; i < system.size(); i++) {
			store.setCertificateEntry("system-" + i, system.get(i));
		}
		return trustManager(store);
	}

	private static X509TrustManager trustManager(KeyStore store) throws GeneralSecurityException {
		TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
		factory.init(store);
		for (TrustManager manager : factory.getTrustManagers()) {
			if (manager instanceof X509TrustManager x509) {
				return x509;
			}
		}
		throw new KeyStoreException("No X509TrustManager in " + factory.getAlgorithm());
	}
}
