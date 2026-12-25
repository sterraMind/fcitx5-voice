package org.fcitx.fcitx5.android.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * [ModelDownloadManager.isTransientDownloadError] decides whether a failed attempt is worth
 * retrying. DNS, connection and timeout failures are transient (they are exactly what a locked
 * screen or a flaky Wi-Fi handoff produces); checksum mismatches, HTTP 4xx and programming
 * errors are not, because retrying them only wastes the user's data.
 */
class ModelDownloadManagerTest {
    @Test
    fun dnsFailuresAreTransient() {
        assertTrue(ModelDownloadManager.isTransientDownloadError(UnknownHostException("hf-mirror.com")))
    }

    @Test
    fun connectionFailuresAreTransient() {
        assertTrue(ModelDownloadManager.isTransientDownloadError(ConnectException("refused")))
        assertTrue(ModelDownloadManager.isTransientDownloadError(SocketException("reset by peer")))
        assertTrue(ModelDownloadManager.isTransientDownloadError(SocketTimeoutException("read timed out")))
    }

    @Test
    fun interruptedReadsAndTlsHandshakesAreTransient() {
        assertTrue(ModelDownloadManager.isTransientDownloadError(java.io.InterruptedIOException()))
        assertTrue(ModelDownloadManager.isTransientDownloadError(SSLException("handshake failed")))
    }

    @Test
    fun serverErrorsAreTransientButClientErrorsAreNot() {
        assertTrue(ModelDownloadManager.isTransientDownloadError(ModelDownloadManager.HttpException(500, "HTTP 500")))
        assertTrue(ModelDownloadManager.isTransientDownloadError(ModelDownloadManager.HttpException(503, "HTTP 503")))
        assertFalse(ModelDownloadManager.isTransientDownloadError(ModelDownloadManager.HttpException(404, "HTTP 404")))
        assertFalse(ModelDownloadManager.isTransientDownloadError(ModelDownloadManager.HttpException(403, "HTTP 403")))
    }

    @Test
    fun checksumMismatchesAndOtherIoErrorsAreNotRetried() {
        assertFalse(ModelDownloadManager.isTransientDownloadError(IOException("Checksum mismatch for model.int8.onnx")))
        assertFalse(ModelDownloadManager.isTransientDownloadError(IOException("HTTP 200 for https://example.com")))
        assertFalse(ModelDownloadManager.isTransientDownloadError(IllegalStateException("unexpected")))
    }
}