package com.andrerinas.openheadunit.connection.carkey

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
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
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [28])
class CarKeyBroadcastReceiverKeyTest {
    private val media = "com.ecarx.intent.action.MEDIA_BUTTON"
    private val key = "com.ecarx.media.action.KEY_EVENT"

    @Test fun `service startup registers both ECARX actions until teardown`() {
        val app = RuntimeEnvironment.getApplication()
        val shadow = shadowOf(app)
        fun ecarxReceivers() = shadow.registeredReceivers.filter { it.broadcastReceiver is CarKeyBroadcastReceiver }
        // Robolectric also includes the manifest receiver before the service starts.
        val initialReceivers = ecarxReceivers()
        val manager = CarKeysManager()
        try {
            manager.registerIdleReceivers(app)
            manager.registerIdleReceivers(app)
            val filter = (ecarxReceivers() - initialReceivers.toSet()).single().intentFilter
            assertEquals(setOf(media, key), (0 until filter.countActions()).map(filter::getAction).toSet())
        } finally {
            manager.unregisterAll()
        }
        assertEquals(initialReceivers, ecarxReceivers())
    }

    @Test fun `the ECARX receiver ignores standard Android media button broadcasts`() {
        val app = RuntimeEnvironment.getApplication()
        val before = shadowOf(app).broadcastIntents.size
        CarKeyBroadcastReceiver().onReceive(app, Intent(Intent.ACTION_MEDIA_BUTTON).putExtra("cmd", "play"))
        assertEquals(before, shadowOf(app).broadcastIntents.size)
    }

    @Test fun `both ECARX formats label each press and release for learning without a projection resend`() {
        val app = RuntimeEnvironment.getApplication()
        val receiver = CarKeyBroadcastReceiver()
        // Attach the real dependency container without starting unrelated OEM services.
        val headunit = App()
        ReflectionHelpers.callInstanceMethod<Unit>(headunit, "attachBaseContext", ClassParameter.from(Context::class.java, app))
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = headunit
        }
        val before = shadowOf(app).broadcastIntents.size
        receiver.onReceive(context, Intent(media).putExtra("cmd", "next").putExtra("keycode", KeyEvent.KEYCODE_VOLUME_UP))
        receiver.onReceive(context, Intent(key).putExtra("key_code", KeyEvent.KEYCODE_MEDIA_PREVIOUS))
        val play = KeyEvent.KEYCODE_MEDIA_PLAY
        receiver.onReceive(context, Intent(key).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(1L, 1L, KeyEvent.ACTION_DOWN, play, 0)))
        receiver.onReceive(context, Intent(key).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(1L, 2L, KeyEvent.ACTION_DOWN, play, 1)))
        receiver.onReceive(context, Intent(key).putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(1L, 3L, KeyEvent.ACTION_UP, play, 0)))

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
