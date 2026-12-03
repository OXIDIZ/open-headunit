package com.andrerinas.openheadunit.location

import android.app.Application
import android.location.Location
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [28])
class CarGnssBridgeClientTest {
    @Test fun forwardsLiveEstimatedFixAndIgnoresCachedOrInvalidFrames() {
        withClient { server, fixes ->
            server.accept().use { socket ->
                val output = socket.getOutputStream()
                output.send(fix(1))
                output.send("broken JSON")
                output.send(fix(2, coordinates = """"lat":91,"lon":37"""))
                output.send(fix(3, kind = "estimated", extra = ""","speed_mps":12.5,"acc_m":4,"bearing_deg":85,"alt_m":160"""))

                val location = fixes.poll(3, TimeUnit.SECONDS)
                assertNotNull(location)
                assertEquals(3L, location!!.time)
                assertEquals(55.0, location.latitude, 0.0)
                assertEquals(37.0, location.longitude, 0.0)
                assertEquals(12.5f, location.speed, 0f)
                assertEquals(4f, location.accuracy, 0f)
                assertEquals(85f, location.bearing, 0f)
                assertEquals(160.0, location.altitude, 0.0)
                assertNull(fixes.poll(150, TimeUnit.MILLISECONDS))
            }
        }
    }

    @Test fun reconnectWaitsForLiveDataAgain() {
        withClient { server, fixes ->
            server.accept().use { socket ->
                socket.getOutputStream().send(fix(1))
                socket.getOutputStream().send(fix(2))
                assertEquals(2L, fixes.poll(3, TimeUnit.SECONDS)?.time)
            }

            server.accept().use { socket ->
                socket.getOutputStream().send(fix(3))
                socket.getOutputStream().send(fix(4, extra = ""","acc_m":null,"speed_mps":-1,"bearing_deg":900"""))
                val location = fixes.poll(3, TimeUnit.SECONDS)
                assertNotNull(location)
                assertEquals(4L, location!!.time)
                assertFalse(location.hasAccuracy())
                assertFalse(location.hasSpeed())
                assertFalse(location.hasBearing())
            }
        }
    }

    private fun withClient(run: (ServerSocket, LinkedBlockingQueue<Location>) -> Unit) {
        val loopback = InetAddress.getByName("127.0.0.1")
        val fixes = LinkedBlockingQueue<Location>()
        ServerSocket(0, 1, loopback).use { server ->
            server.soTimeout = 5000
            val client = CarGnssBridgeClient(InetSocketAddress(loopback, server.localPort)) { fixes.add(it) }
            client.start()
            try {
                run(server, fixes)
            } finally {
                client.stop()
            }
        }
    }

    private fun fix(
        time: Long,
        kind: String = "gnss",
        coordinates: String = """"lat":55,"lon":37""",
        extra: String = ""
    ) = """{"v":1,"time_ms":$time,$coordinates,"fix":"$kind"$extra}"""

    private fun OutputStream.send(line: String) {
        write("$line\n".toByteArray(Charsets.UTF_8))
        flush()
    }
}
