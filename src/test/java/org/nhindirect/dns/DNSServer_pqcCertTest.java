package org.nhindirect.dns;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.interfaces.RSAKey;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.crypto.SecretKey;

import org.bouncycastle.asn1.x509.KeyUsage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.nhindirect.common.crypto.impl.BootstrappedKeyStoreProtectionManager;
import org.nhindirect.config.model.CertPolicy;
import org.nhindirect.config.model.Certificate;
import org.nhindirect.config.model.utils.CertUtils;
import org.nhindirect.dns.PqcTestCerts.TestCert;
import org.nhindirect.policy.PolicyLexicon;
import org.xbill.DNS.CERTRecord;
import org.xbill.DNS.DClass;
import org.xbill.DNS.Flags;
import org.xbill.DNS.Message;
import org.xbill.DNS.Name;
import org.xbill.DNS.Record;
import org.xbill.DNS.Section;
import org.xbill.DNS.SimpleResolver;
import org.xbill.DNS.Type;

/**
 * Publishes post-quantum and composite certificates through the configuration service and queries them from a running
 * DNS server.  RSA is included as a control.
 */
public class DNSServer_pqcCertTest extends SpringBaseTest
{
	private static Stream<String> signingOnlyAlgorithms()
	{
		return Stream.of("ML-DSA-44", "ML-DSA-65", "ML-DSA-87",
				"MLDSA65-ECDSA-P256-SHA512", "MLDSA65-ECDSA-P384-SHA512", "MLDSA65-Ed25519-SHA512");
	}

	private static Stream<String> encryptionAlgorithms()
	{
		return Stream.of("RSA",
				"ML-KEM-512", "ML-KEM-768", "ML-KEM-1024",
				"MLKEM768-X25519-SHA3-256", "MLKEM768-ECDH-P256-SHA3-256", "MLKEM768-ECDH-P384-SHA3-256");
	}

	@BeforeEach
	public void startServer() throws Exception
	{
		dnsServer.startServer();
	}

	@ParameterizedTest
	@MethodSource("encryptionAlgorithms")
	public void certRecord_overTcp_servesCertificateUnchanged(String alg) throws Exception
	{
		final TestCert testCert = PqcTestCerts.leaf(alg);
		publish(testCert.owner, testCert.cert.getEncoded());

		final List<CERTRecord> records = query(testCert.owner, true, false).records;

		assertEquals(1, records.size());
		final CERTRecord record = records.get(0);
		assertEquals(CERTRecord.PKIX, record.getCertType());
		assertArrayEquals(testCert.cert.getEncoded(), record.getCert());

		if (testCert.cert.getPublicKey() instanceof RSAKey)
		{
			assertTrue(record.getKeyTag() != 0);
		}
		else
		{
			// RFC 4398: with no DNSSEC algorithm number, the algorithm MUST be zero and the key tag SHOULD be zero
			assertEquals(0, record.getAlgorithm());
			assertEquals(0, record.getKeyTag());
		}
	}

	@ParameterizedTest
	@MethodSource("encryptionAlgorithms")
	public void certRecord_overUdp_truncatesThenSucceedsOverTcp(String alg) throws Exception
	{
		final TestCert testCert = PqcTestCerts.leaf(alg);
		publish(testCert.owner, testCert.cert.getEncoded());

		// an UDP reply that does not fall back shows the truncation bit and no certificate
		final Reply udpOnly = query(testCert.owner, false, true);
		assertTrue(udpOnly.truncated);
		assertEquals(0, udpOnly.records.size());

		// the default resolver behaviour retries over TCP
		final Reply fallback = query(testCert.owner, false, false);
		assertEquals(1, fallback.records.size());
		assertArrayEquals(testCert.cert.getEncoded(), fallback.records.get(0).getCert());
	}

	@ParameterizedTest
	@MethodSource("encryptionAlgorithms")
	public void certRecord_storedWithPrivateKey_servesOnlyTheCertificate(String alg) throws Exception
	{
		final TestCert p12Cert = PqcTestCerts.leaf(alg);
		publish(p12Cert.owner, p12Cert.toPkcs12());
		assertArrayEquals(p12Cert.cert.getEncoded(), query(p12Cert.owner, true, false).records.get(0).getCert());

		certRepo.deleteAll().block();

		final BootstrappedKeyStoreProtectionManager wrapper =
				new BootstrappedKeyStoreProtectionManager("thirtyTwoBytePassPhraseForAes256", "thirtyTwoBytePassPhraseForAes256");
		final TestCert wrappedCert = PqcTestCerts.leaf(alg);
		publish(wrappedCert.owner, CertUtils.certAndWrappedKeyToRawByteFormat(wrapper.wrapWithSecretKey(
				(SecretKey)wrapper.getPrivateKeyProtectionKey(), wrappedCert.keyPair.getPrivate()), wrappedCert.cert));

		final List<CERTRecord> records = query(wrappedCert.owner, true, false).records;
		assertEquals(1, records.size());
		assertArrayEquals(wrappedCert.cert.getEncoded(), records.get(0).getCert());
	}

	@Test
	public void certRecords_rsaAndPqcForOneAddress_allServed() throws Exception
	{
		final String owner = "transition@pqc.test";
		final List<byte[]> published = Arrays.asList(PqcTestCerts.leaf("RSA").cert.getEncoded(),
				PqcTestCerts.leaf("ML-KEM-768").cert.getEncoded(),
				PqcTestCerts.leaf("MLKEM768-X25519-SHA3-256").cert.getEncoded());
		for (byte[] cert : published)
			publish(owner, cert);

		final List<CERTRecord> records = query(owner, true, false).records;

		assertEquals(published.size(), records.size());
		for (byte[] cert : published)
			assertTrue(records.stream().anyMatch(record -> Arrays.equals(cert, record.getCert())));
	}

	@ParameterizedTest
	@MethodSource("signingOnlyAlgorithms")
	public void certRecord_signingOnlyCertificate_notServed(String alg) throws Exception
	{
		final TestCert testCert = PqcTestCerts.leaf(alg);
		publish(testCert.owner, testCert.cert.getEncoded());

		assertEquals(0, query(testCert.owner, true, false).records.size());
	}

	@Test
	public void certRecords_signingAndEncryptionCertsForOneAddress_onlyEncryptionServed() throws Exception
	{
		final String owner = "split@pqc.test";
		final byte[] encryption = PqcTestCerts.leaf("ML-KEM-768").cert.getEncoded();
		publish(owner, PqcTestCerts.leaf("ML-DSA-65").cert.getEncoded());
		publish(owner, PqcTestCerts.leaf("RSA", KeyUsage.digitalSignature).cert.getEncoded());
		publish(owner, encryption);

		final List<CERTRecord> records = query(owner, true, false).records;

		assertEquals(1, records.size());
		assertArrayEquals(encryption, records.get(0).getCert());
	}

	@ParameterizedTest
	@MethodSource("encryptionAlgorithms")
	public void certRecord_noKeyUsageExtension_notServed(String alg) throws Exception
	{
		final TestCert testCert = PqcTestCerts.leaf(alg, 0);
		assertNull(testCert.cert.getKeyUsage());
		publish(testCert.owner, testCert.cert.getEncoded());

		assertEquals(0, query(testCert.owner, true, false).records.size());
	}

	@Test
	public void certRecord_noKeyUsageExtension_notServedEvenIfPolicyAllowsIt() throws Exception
	{
		final TestCert testCert = PqcTestCerts.leaf("RSA", 0);
		publish(testCert.owner, testCert.cert.getEncoded());

		// a policy that every certificate passes does not override the key usage check
		final CertPolicy policy = new CertPolicy();
		policy.setLexicon(PolicyLexicon.SIMPLE_TEXT_V1);
		policy.setPolicyName("AllowAll");
		policy.setPolicyData("X509.TBS.SubjectPublicKeyInfo.Size > 0".getBytes());
		certPolService.addPolicy(policy);

		try
		{
			dnsStore.setCertPolicyName("AllowAll");
			assertNotNull(dnsStore.polExpression);
			assertTrue(dnsStore.isCertCompliantWithPolicy(testCert.cert));

			assertEquals(0, query(testCert.owner, true, false).records.size());
		}
		finally
		{
			dnsStore.setCertPolicyName("");
		}
	}

	private void publish(String owner, byte[] data) throws Exception
	{
		final Certificate cert = new Certificate();
		cert.setOwner(owner);
		cert.setData(data);
		certService.addCertificate(cert);
	}

	private static class Reply
	{
		private boolean truncated;
		private List<CERTRecord> records;
	}

	private Reply query(String owner, boolean tcp, boolean ignoreTruncation) throws Exception
	{
		final SimpleResolver resolver = new SimpleResolver("127.0.0.1");
		resolver.setPort(settings.getPort());
		resolver.setTCP(tcp);
		resolver.setIgnoreTruncation(ignoreTruncation);
		resolver.setTimeout(Duration.ofSeconds(10));

		final Message response = resolver.send(Message.newQuery(
				Record.newRecord(Name.fromString(owner.replace('@', '.') + "."), Type.CERT, DClass.IN)));

		final Reply retVal = new Reply();
		retVal.truncated = response.getHeader().getFlag(Flags.TC);
		retVal.records = response.getSection(Section.ANSWER).stream().filter(CERTRecord.class::isInstance)
				.map(CERTRecord.class::cast).collect(Collectors.toList());
		return retVal;
	}
}
