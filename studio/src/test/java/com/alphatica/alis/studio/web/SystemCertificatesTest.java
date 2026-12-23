package com.alphatica.alis.studio.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SystemCertificatesTest {

	@TempDir
	Path directory;

	@Test
	void shouldReadAllCertificatesOfBundleWithComments() throws Exception {
		List<X509Certificate> certificates = SystemCertificates.read(bundle());

		assertEquals(List.of("Certum Trusted Root CA", "Certum EC-384 CA"), certificates.stream().map(SystemCertificatesTest::commonName).toList());
	}

	@Test
	void shouldUseFirstExistingFile() throws Exception {
		assertEquals(2, SystemCertificates.linux(List.of(directory.resolve("missing.crt"), bundle(), directory)).size());
	}

	@Test
	void shouldReturnNoCertificatesWithoutFile() throws Exception {
		assertEquals(List.of(), SystemCertificates.linux(List.of(directory.resolve("missing.crt"), directory)));
	}

	@Test
	void shouldTrustJavaAndSystemCertificates() throws Exception {
		List<X509Certificate> system = SystemCertificates.read(bundle());

		Set<X509Certificate> trusted = Set.of(SystemCertificates.trustManager(system).getAcceptedIssuers());

		assertTrue(trusted.containsAll(system));
		assertTrue(trusted.containsAll(Arrays.asList(javaTrustManager().getAcceptedIssuers())));
	}

	private static Path bundle() throws URISyntaxException {
		return Path.of(Objects.requireNonNull(SystemCertificatesTest.class.getResource("/certificates/bundle.pem")).toURI());
	}

	private static String commonName(X509Certificate certificate) {
		String subject = certificate.getSubjectX500Principal().getName();
		return Arrays.stream(subject.split(",")).filter(part -> part.startsWith("CN=")).findFirst().orElseThrow().substring(3);
	}

	private static X509TrustManager javaTrustManager() throws GeneralSecurityException {
		TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
		factory.init((KeyStore) null);
		return (X509TrustManager) factory.getTrustManagers()[0];
	}
}
