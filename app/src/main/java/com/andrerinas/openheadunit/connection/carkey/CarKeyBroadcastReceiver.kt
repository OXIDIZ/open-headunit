package com.andrerinas.openheadunit.connection.carkey

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.input.LockedInputPolicy
import com.andrerinas.openheadunit.input.ProjectionKeyPolicy
import com.andrerinas.openheadunit.utils.AppLog

/**
 * ECARX steering-wheel and hardware-button receiver for this Geely fork.
 */
class CarKeyBroadcastReceiver : BroadcastReceiver(), CarKeyReceiver {

    companion object {
        val ACTIONS = arrayOf(
            "com.ecarx.media.action.KEY_EVENT",
            "com.ecarx.intent.action.MEDIA_BUTTON"
        )
    }

    private var context: Context? = null

    override val isSupported = true
    override val isSUNeeded = false

    override fun register(context: Context) {
        this.context = context

        val filter = IntentFilter().apply {
            priority = 1000
            ACTIONS.forEach { addAction(it) }
        }

        ContextCompat.registerReceiver(
            context,
            this,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
    }

    override fun unregister() {
        this.context?.unregisterReceiver(this)
        this.context = null
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in ACTIONS) return
        AppLog.i("CarKeyReceiver: Handling intent action: $action")

        // Broadcast for KeymapFragment debugger (raw intent data)
        context.sendBroadcast(Intent(CarKeyReceiver.DEBUG_KEY_ACTION).apply {
            setPackage(context.packageName)
            putExtra("action", action)
            intent.extras?.let { putExtras(it) }
        })

        val event = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        val command = intent.getStringExtra("command") ?: intent.getStringExtra("cmd")
        val keyCode = event?.keyCode ?: if (command == null) {
            intent.getIntExtra("keycode", -1).takeIf { it > 0 }
                ?: intent.getIntExtra("key_code", -1).takeIf { it > 0 }
        } else null

        if (isOrderedBroadcast) {
            val app = App.provide(context)
            val routing = app.settings.mediaKeyRouting
            val btLink = if (keyCode != null && ProjectionKeyPolicy.isMediaKey(keyCode)) {
                app.commManager.btMediaLinkForKeys()
            } else {
                null
            }
            val keepsKey = ProjectionKeyPolicy.firmwareKeepsKey(
                keyCode = keyCode,
                bindings = app.settings.keyBindings,
                volumeToPhone = app.settings.volumeKeysToPhone,
                locked = LockedInputPolicy.engaged,
                learning = app.commManager.keyLearning?.invoke() == true,
                mediaKeyRouting = routing,
                btMediaLinkActive = btLink,
            )
            if (app.commManager.isConnected && !keepsKey) {
                abortBroadcast()
            }
        }

        if (event != null) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                handleKey(context, event.keyCode, true, downTime = event.downTime)
            } else if (event.action == KeyEvent.ACTION_UP) {
                handleKey(context, event.keyCode, false, downTime = event.downTime)
            }
            return
        }

        val click = when (command?.lowercase()) {
            "next", "skip_next", "skip" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous", "skip_previous", "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "play", "start" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "togglepause", "playpause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            null -> keyCode
            else -> null
        }
        if (click != null) handleClick(context, click)
    }
}
