package com.andrerinas.openheadunit.location

import android.location.Location
import android.os.SystemClock
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.useSocket
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

/** Reads the bridge's local JSON stream for the lifetime of a LOCATION subscription. */
internal class CarGnssBridgeClient(
    private val address: InetSocketAddress = InetSocketAddress("127.0.0.1", 10111),
    private val onLocation: (Location) -> Unit
) {
    @Volatile private var worker: Thread? = null
    private var socket: Socket? = null

    @Synchronized fun start() {
        if (worker != null) return
        val thread = Thread(::receive, "CarGnssBridge")
        worker = thread
        thread.start()
    }

    @Synchronized fun stop() {
        val thread = worker
        worker = null
        thread?.interrupt()
        try {
            socket?.close()
        } catch (_: IOException) {
            // The socket might have already been closed by the reader.
        }
        socket = null
    }

    private fun receive() {
        val owner = Thread.currentThread()
        var retryReported = false
        while (worker === owner) {
            try {
                Socket().useSocket { link ->
                    synchronized(this) {
                        if (worker !== owner) return
                        socket = link
                    }
                    link.connect(address, CONNECT_TIMEOUT_MS)
                    link.soTimeout = READ_TIMEOUT_MS
                    readFixes(link, owner) { retryReported = false }
                }
            } catch (e: IOException) {
                if (worker === owner && !retryReported) {
                    AppLog.i("CarGnssBridge: stream unavailable (${e.javaClass.simpleName}), retrying")
                    retryReported = true
                }
            } finally {
                synchronized(this) {
                    if (worker === owner) socket = null
                }
            }
            try {
                Thread.sleep(RETRY_DELAY_MS)
            } catch (_: InterruptedException) {
                return
            }
        }
    }

    private fun readFixes(link: Socket, owner: Thread, onStreaming: () -> Unit) {
        val input = BufferedInputStream(link.getInputStream())
        val frame = ByteArray(MAX_FRAME_BYTES)
        var seenFirstFix = false
        var lastFixAt = 0L
        var nextReport = 0L
        var fixCount = 0
        var estimatedCount = 0
        var longestGap = 0L

        while (worker === owner) {
            var length = 0
            while (true) {
                val byte = input.read()
                if (byte < 0) throw EOFException()
                if (byte == '\n'.code) break
                if (length == frame.size) throw IOException("Car GNSS Bridge frame is too long")
                frame[length++] = byte.toByte()
            }

            val fix = parseFix(String(frame, 0, length, Charsets.UTF_8)) ?: continue
            // On connect, Bridge can send a cached point with a refreshed wall-clock timestamp.
            if (!seenFirstFix) {
                seenFirstFix = true
                continue
            }
            synchronized(this) {
                if (worker !== owner) return
                onLocation(fix.location)
            }

            val now = SystemClock.elapsedRealtime()
            if (nextReport == 0L) {
                AppLog.i("CarGnssBridge: receiving live fixes")
                onStreaming()
                nextReport = now + REPORT_INTERVAL_MS
            }
            if (lastFixAt != 0L) longestGap = maxOf(longestGap, now - lastFixAt)
            lastFixAt = now
            fixCount++
            if (fix.estimated) estimatedCount++
            if (now >= nextReport) {
                AppLog.i("CarGnssBridge: fixes in last 10s=$fixCount, estimated=$estimatedCount, max gap=${longestGap}ms")
                nextReport = now + REPORT_INTERVAL_MS
                fixCount = 0
                estimatedCount = 0
                longestGap = 0
            }
        }
    }

    private data class Fix(val location: Location, val estimated: Boolean)

    private companion object {
        const val CONNECT_TIMEOUT_MS = 1000
        const val READ_TIMEOUT_MS = 5000
        const val RETRY_DELAY_MS = 2000L
        const val REPORT_INTERVAL_MS = 10_000L
        const val MAX_FRAME_BYTES = 4096

        fun parseFix(line: String): Fix? {
            val json = try {
                JSONObject(line)
            } catch (_: JSONException) {
                return null
            }
            if (json.optInt("v") != 1) return null
            val estimated = when (json.optString("fix")) {
                "gnss" -> false
                "estimated" -> true
                else -> return null
            }
            val latitude = json.optDouble("lat")
            val longitude = json.optDouble("lon")
            val timestamp = json.optLong("time_ms")
            if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0 || timestamp <= 0L) return null

            val location = Location("car-gnss-bridge").apply {
                this.latitude = latitude
                this.longitude = longitude
                time = timestamp
                json.optDouble("alt_m").takeIf { it.isFinite() }?.let { altitude = it }
                json.optDouble("acc_m").toFloat().takeIf { it.isFinite() && it >= 0f }?.let { accuracy = it }
                json.optDouble("speed_mps").toFloat().takeIf { it.isFinite() && it >= 0f }?.let { speed = it }
                json.optDouble("bearing_deg").toFloat().takeIf { it >= 0f && it < 360f }?.let { bearing = it }
            }
            return Fix(location, estimated)
        }
    }
}
