package org.nhindirect.dns;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.Security;
import java.security.cert.X509Certificate;
import java.util.Date;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

/**
 * Generates post-quantum, composite and RSA (control) certificates for tests.  Certificates are generated at run time
 * so no key material has to be checked in.
 */
public class PqcTestCerts
{
	private static final String CA_ALG = "ML-DSA-65";

	private static KeyPair caKeyPair;

	static
	{
		Security.addProvider(new BouncyCastleProvider());
	}

	public static class TestCert
	{
		public final X509Certificate cert;
		public final KeyPair keyPair;
		public final String owner;

		private TestCert(X509Certificate cert, KeyPair keyPair, String owner)
		{
			this.cert = cert;
			this.keyPair = keyPair;
			this.owner = owner;
		}

		/** A PKCS12 file holding the certificate and private key, protected with an empty pass phrase */
		public byte[] toPkcs12() throws Exception
		{
			final KeyStore store = KeyStore.getInstance("PKCS12", "BC");
			store.load(null, null);
			store.setKeyEntry("privCert", keyPair.getPrivate(), "".toCharArray(), new java.security.cert.Certificate[] {cert});

			final ByteArrayOutputStream out = new ByteArrayOutputStream();
			store.store(out, "".toCharArray());
			return out.toByteArray();
		}
	}

	/** An end entity certificate issued by an ML-DSA CA */
	public static TestCert leaf(String keyAlg) throws Exception
	{
		final boolean kem = keyAlg.startsWith("ML-KEM") || keyAlg.startsWith("MLKEM");

		// RSA certificates are used for both signing and encryption
		final int keyUsage = kem ? KeyUsage.keyEncipherment : 
				keyAlg.equals("RSA") ? KeyUsage.digitalSignature | KeyUsage.keyEncipherment : KeyUsage.digitalSignature;

		return leaf(keyAlg, keyUsage);
	}

	/** An end entity certificate with specific key usage bits, or no key usage extension if the bits are zero */
	public static TestCert leaf(String keyAlg, int keyUsage) throws Exception
	{
		final String owner = keyAlg.toLowerCase().replaceAll("[^a-z0-9]", "") + "@pqc.test";
		final KeyPair keyPair = generateKeyPair(keyAlg);

		return new TestCert(create(owner, keyPair, "CN=PQC Test CA", caKeyPair(), CA_ALG, false, keyUsage), keyPair, owner);
	}

	/** An RSA key encipherment certificate for a specific email address */
	public static X509Certificate rsaEncryptionCert(String email) throws Exception
	{
		return create(email, generateKeyPair("RSA"), "CN=PQC Test CA", caKeyPair(), CA_ALG, false, KeyUsage.keyEncipherment);
	}

	/** A self signed CA certificate, as would be loaded as a trust anchor */
	public static TestCert ca(String keyAlg) throws Exception
	{
		final String owner = keyAlg.toLowerCase().replaceAll("[^a-z0-9]", "") + ".pqc.test";
		final KeyPair keyPair = generateKeyPair(keyAlg);

		return new TestCert(create(owner, keyPair, "CN=" + owner, keyPair, keyAlg, true,
				KeyUsage.keyCertSign | KeyUsage.cRLSign), keyPair, owner);
	}

	private static synchronized KeyPair caKeyPair() throws Exception
	{
		if (caKeyPair == null)
			caKeyPair = generateKeyPair(CA_ALG);

		return caKeyPair;
	}

	private static KeyPair generateKeyPair(String alg) throws Exception
	{
		final KeyPairGenerator generator = KeyPairGenerator.getInstance(alg, "BC");
		if (alg.equals("RSA"))
			generator.initialize(2048);

		return generator.generateKeyPair();
	}

	private static X509Certificate create(String owner, KeyPair subject, String issuerDn, KeyPair issuer, String issuerAlg,
			boolean isCa, int keyUsage) throws Exception
	{
		final Date notBefore = new Date((System.currentTimeMillis() / 1000 - 86400) * 1000);
		final Date notAfter = new Date(notBefore.getTime() + 365L * 86400000L);

		final JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(new X500Name(issuerDn),
				BigInteger.valueOf(System.nanoTime()), notBefore, notAfter, new X500Name("CN=" + owner), subject.getPublic());

		builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(isCa));
		if (keyUsage != 0)
			builder.addExtension(Extension.keyUsage, true, new KeyUsage(keyUsage));
		builder.addExtension(Extension.subjectAlternativeName, false,
				new GeneralNames(new GeneralName(owner.contains("@") ? GeneralName.rfc822Name : GeneralName.dNSName, owner)));

		return new JcaX509CertificateConverter().setProvider("BC").getCertificate(builder.build(
				new JcaContentSignerBuilder(issuerAlg.equals("RSA") ? "SHA256withRSA" : issuerAlg).setProvider("BC").build(issuer.getPrivate())));
	}
}
