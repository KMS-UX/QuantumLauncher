package com.quantumos.comms

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.quantumos.appshell.engageFieldUnitDisplay
import com.quantumos.appshell.hideSystemBars
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import com.quantumos.appshell.Phosphor
import com.quantumos.appshell.PhosphorHueRuntime
import com.quantumos.comms.link.FieldNetStatus
import com.quantumos.comms.ui.components.AppShell
import com.quantumos.comms.ui.screens.CommsScreen

/*
 * COMMS -- docked into the launcher's shared App Shell (Core Apps Fix-Pass, Decision 86). Launched
 * internally by the launcher's COMMS instrument tile via a plain Intent (same task, no
 * NEW_TASK/CLEAR_TOP) after the stepped PLEASE STANDBY hand-off beat. No BackHandler is added here
 * -- the Shell owns back once docked, so the system/predictive back gesture simply finishes this
 * Activity and returns to the still-live LauncherActivity on HOME. The "◄ HOME" line in AppShell's
 * header is the same return path, made explicit and tappable.
 */
class CommsActivity : ComponentActivity() {

    private val viewModel: CommsViewModel by viewModels()

    /** The channel and the unsent line go together: a line for one unit must not come back on FIELD-NET. */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_CHANNEL, viewModel.state.value.selectedChannel)
        outState.putString(KEY_INPUT, viewModel.state.value.currentInput)
    }

    override fun onStop() {
        super.onStop()
        // Turning or folding the unit rebuilds the screen, and the net stays up through that.
        if (!isChangingConfigurations) viewModel.onHidden()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // A transient reveal, a fold/unfold or coming back from another app all leave
        // the system bars showing. Re-hide whenever this window is the one in front.
        if (hasFocus) hideSystemBars()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        engageFieldUnitDisplay()
        savedInstanceState?.let { viewModel.restore(it.getString(KEY_CHANNEL), it.getString(KEY_INPUT)) }
        setContent {
            // Reads PhosphorHueRuntime (Core Apps Polish Pass, Item 2) -- the one process-wide live
            // source of truth every docked module + CONFIG + the launcher shares.
            val context = LocalContext.current
            PhosphorHueRuntime.init(context)
            val hue by PhosphorHueRuntime.activeHue.collectAsState()
            val bright = Phosphor.bright(hue)

            // The net closes when the screen goes dark, so while it's open the screen stays on.
            // Otherwise a unit waiting for a message would go deaf by itself.
            val net by viewModel.fieldNetState.collectAsState()
            val listening = net.status in LISTENING
            DisposableEffect(listening) {
                if (listening) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            }

            AppShell(
                title = "Comms",
                themeColor = bright,
                onReturnHome = { finish() }
            ) { padding: PaddingValues ->
                CommsScreen(
                    viewModel = viewModel,
                    hue = hue,
                    onCycleHue = { PhosphorHueRuntime.cycleHue(context) },
                    contentPadding = padding
                )
            }
        }
    }

    private companion object {
        const val KEY_CHANNEL = "comms_channel"
        const val KEY_INPUT = "comms_input"
        val LISTENING = setOf(FieldNetStatus.ON_NET, FieldNetStatus.LISTEN_ONLY)
    }
}
