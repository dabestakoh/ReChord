package com.music.bitchord

import com.music.bitchord.data.packages.PackageDownloader
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

class PackageDownloaderTest {

    private val secure = MockWebServer()
    private val plain = MockWebServer()
    private lateinit var downloader: PackageDownloader

    @Before
    fun setUp() {
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val name = X500Name("CN=localhost")
        val now = System.currentTimeMillis()
        val certificate = JcaX509CertificateConverter().getCertificate(
            JcaX509v3CertificateBuilder(
                name, BigInteger.ONE, Date(now - 60_000), Date(now + 3_600_000), name, keys.public,
            ).build(JcaContentSignerBuilder("SHA256withRSA").build(keys.private)),
        )
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry("server", keys.private, CharArray(0), arrayOf(certificate))
            setCertificateEntry("trusted", certificate)
        }
        val keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            .apply { init(store, CharArray(0)) }.keyManagers
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            .apply { init(store) }.trustManagers.filterIsInstance<X509TrustManager>().single()
        val tls = SSLContext.getInstance("TLS").apply { init(keyManagers, arrayOf(trust), null) }

        secure.useHttps(tls.socketFactory, false)
        // HTTP/1 only: the server's own negotiation calls into an OkHttp the app isn't on.
        secure.protocolNegotiationEnabled = false
        secure.start()
        plain.start()
        downloader = PackageDownloader(
            OkHttpClient.Builder()
                .sslSocketFactory(tls.socketFactory, trust)
                .hostnameVerifier { _, _ -> true }
                .build(),
        )
    }

    @After
    fun tearDown() {
        runCatching { secure.shutdown() }
        runCatching { plain.shutdown() }
    }

    private fun link(server: MockWebServer) = server.url("/a.rechordskin").toString()

    @Test
    fun `an https link is fetched, spaces around it and all`() {
        secure.enqueue(MockResponse().setBody("skin"))

        assertArrayEquals("skin".toByteArray(), downloader.download("  ${link(secure)}\n", 10))
    }

    @Test
    fun `a plain http link is refused without being asked for`() {
        assertThrows(IOException::class.java) { downloader.download(link(plain), 10) }
        assertEquals(0, plain.requestCount)
    }

    @Test
    fun `a redirect to plain http is never followed`() {
        secure.enqueue(MockResponse().setResponseCode(302).setHeader("Location", link(plain)))
        plain.enqueue(MockResponse().setBody("skin"))

        assertThrows(IOException::class.java) { downloader.download(link(secure), 10) }
        assertEquals(1, secure.requestCount)
        assertEquals(0, plain.requestCount)
    }

    @Test
    fun `a redirect that stays on https is followed`() {
        secure.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/moved"))
        secure.enqueue(MockResponse().setBody("skin"))

        assertArrayEquals("skin".toByteArray(), downloader.download(link(secure), 10))
    }

    @Test
    fun `a file past the limit is refused, whether or not it says its size`() {
        secure.enqueue(MockResponse().setBody("x".repeat(11)))
        secure.enqueue(MockResponse().setChunkedBody("x".repeat(11), 4))

        repeat(2) { assertThrows(IOException::class.java) { downloader.download(link(secure), 10) } }
        assertEquals(2, secure.requestCount)
    }

    @Test
    fun `an error page is not a file`() {
        secure.enqueue(MockResponse().setResponseCode(404).setBody("gone"))

        assertThrows(IOException::class.java) { downloader.download(link(secure), 10) }
        assertEquals(1, secure.requestCount)
    }

    @Test
    fun `text that isn't a link is refused`() {
        listOf("", "skin", "file:///sdcard/a.rechordskin", "content://a/b").forEach {
            assertThrows(IOException::class.java) { downloader.download(it, 10) }
        }
    }
}
