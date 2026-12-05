package io.github.mohammedelsayedahmed.hopscreen.aa

import java.io.File
import java.security.KeyFactory
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import org.junit.Assert.assertNotNull
import org.junit.Test

/** Builds the TLS context from the bundled head unit files, with no Android context. */
class AaIdentitySslContextTest {

    private fun asset(name: String) = File("src/main/assets/aa/$name").readBytes()

    private fun loadBundledIdentity(): AaIdentity.Loaded {
        val chain = CertificateFactory.getInstance("X.509")
            .generateCertificates(asset("headunit.crt").inputStream())
            .map { it as X509Certificate }
        val pem = String(asset("headunit.key"), Charsets.US_ASCII)
        val der = Base64.getMimeDecoder().decode(
            pem.lineSequence().filterNot { it.startsWith("-----") }.joinToString(""),
        )
        val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(der))
        return AaIdentity.Loaded(chain, key, "test")
    }

    @Test
    fun `the key store accepts the key entry and the key manager starts`() {
        val identity = loadBundledIdentity()
        assertNotNull(identity.sslContext)
        assertNotNull(identity.sslContextLeafOnly)
    }
}
