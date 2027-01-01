package dev.novalos.launcher.system

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Tracks whether the user has got past the real lock screen. ACTION_USER_PRESENT is the signal;
 * the keyguard state is only consulted at start-up and on resume, because the broadcast is not
 * sent when the process starts late or when the device has no lock screen at all.
 */
class UnlockMonitor(context: Context) {
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private val _userPresent = MutableStateFlow(!keyguard.isKeyguardLocked)
    val userPresent: StateFlow<Boolean> = _userPresent.asStateFlow()

    init {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_USER_PRESENT -> _userPresent.value = true
                    Intent.ACTION_SCREEN_OFF -> _userPresent.value = false
                }
            }
        }
        val filter = IntentFilter(Intent.ACTION_USER_PRESENT).apply { addAction(Intent.ACTION_SCREEN_OFF) }
        // Lives as long as the process, like the launcher itself. Both are protected system broadcasts.
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** Call when the launcher resumes. */
    fun refresh() { _userPresent.value = !keyguard.isKeyguardLocked }
}
