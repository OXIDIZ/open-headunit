package com.andrerinas.openheadunit.connection.carkey

import android.content.Intent
import android.view.KeyEvent
import androidx.core.content.IntentCompat
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.contract.KeyIntent
import com.andrerinas.openheadunit.input.KeyLearnPolicy
import com.andrerinas.openheadunit.input.ProjectionKeyPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = App::class, sdk = [28])
class CarKeyBroadcastReceiverKeyTest {
    private val media = "com.ecarx.intent.action.MEDIA_BUTTON"
    private val key = "com.ecarx.media.action.KEY_EVENT"

    @Test fun `only the two ECARX actions register and foreign explicit commands are ignored`() {
        assertEquals(setOf(media, key), CarKeyBroadcastReceiver.ACTIONS.toSet())
        assertEquals(CarKeyBroadcastReceiver::class.java, CarKeyReceiver.newDefaultReceivers().single().javaClass)
        val app = RuntimeEnvironment.getApplication()
        val before = shadowOf(app).broadcastIntents.size
        CarKeyBroadcastReceiver().onReceive(app, Intent(Intent.ACTION_MEDIA_BUTTON).putExtra("cmd", "play"))
        assertEquals(before, shadowOf(app).broadcastIntents.size)
    }

    @Test fun `both ECARX formats label each press and release for learning without a projection resend`() {
        val app = RuntimeEnvironment.getApplication()
        val receiver = CarKeyBroadcastReceiver()
        val before = shadowOf(app).broadcastIntents.size
        receiver.onReceive(app, Intent(media).putExtra("cmd", "next").putExtra("keycode", KeyEvent.KEYCODE_VOLUME_UP))
        receiver.onReceive(app, Intent(key).putExtra("key_code", KeyEvent.KEYCODE_MEDIA_PREVIOUS))
        val play = KeyEvent.KEYCODE_MEDIA_PLAY
        receiver.onReceive(app, Intent(key).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(1L, 1L, KeyEvent.ACTION_DOWN, play, 0)))
        receiver.onReceive(app, Intent(key).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(1L, 2L, KeyEvent.ACTION_DOWN, play, 1)))
        receiver.onReceive(app, Intent(key).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(1L, 3L, KeyEvent.ACTION_UP, play, 0)))

        val edges = shadowOf(app).broadcastIntents.drop(before).filter { it.action == KeyIntent.action }.map {
            val route = it.getStringExtra(KeyLearnPolicy.EXTRA_ROUTE)
            assertEquals("carkey", route)
            assertFalse(ProjectionKeyPolicy.broadcastSendsKey(route))
            val event = IntentCompat.getParcelableExtra(it, KeyIntent.extraEvent, KeyEvent::class.java)!!
            event.keyCode to event.action
        }
        val expected = listOf(KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS, play)
            .flatMap { listOf(it to KeyEvent.ACTION_DOWN, it to KeyEvent.ACTION_UP) }
        assertEquals(expected, edges)
    }
}
