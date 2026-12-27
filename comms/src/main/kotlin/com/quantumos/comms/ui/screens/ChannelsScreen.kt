package com.quantumos.comms.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quantumos.appshell.SoundRuntime
import com.quantumos.core.SoundCue
import com.quantumos.appshell.ButtonEmphasis
import com.quantumos.appshell.Fonts
import com.quantumos.appshell.Phosphor
import com.quantumos.appshell.QuantumDialog
import com.quantumos.appshell.TwoPane
import com.quantumos.appshell.rememberFoldState
import com.quantumos.appshell.rememberPaneSplit
import com.quantumos.comms.Channel
import com.quantumos.comms.Channels
import com.quantumos.comms.CommsUiState
import com.quantumos.comms.CommsViewModel
import com.quantumos.comms.Delivery
import com.quantumos.comms.LogClock
import com.quantumos.comms.LogEntry
import com.quantumos.core.FieldLink

/*
 * CHANNELS — the field net, the net-wide log, and one channel per unit that has actually spoken.
 *
 * THE SHAPE, AND WHY IT IS TWO VIEWS OF THE SAME TRAFFIC. FIELD-NET is the log a radio operator
 * actually keeps: everything anyone said, in order. A per-callsign channel is the conversation with
 * one unit. Neither substitutes for the other — the log loses who-was-talking-to-whom, the per-peer
 * view loses the ordering across the net — so a transmission lands in both and the Operator picks
 * which lens they want.
 *
 * CHANNELS ARE CREATED BY TRAFFIC, NEVER BY PRESENCE. A unit seen in the roster but silent is a
 * contact, not a conversation; opening a channel for every device that drifts past would fill the
 * list with empty rooms.
 *
 * THE HONESTY PROBLEM THIS SHAPE CREATES, stated where the Operator can see it. A per-callsign
 * channel looks like a private line and is not one: BLE GATT here notifies every subscriber and
 * writes to every linked unit, and the frame carries no addressing at all. So the channel header
 * says so on every peer channel. Adding real addressing is a protocol change, not a UI change, and
 * it is flagged rather than faked.
 */
@Composable
fun ChannelsScreen(
    viewModel: CommsViewModel,
    state: CommsUiState,
    bright: Color,
    dim: Color
) {
    val fold by rememberFoldState()
    val split = rememberPaneSplit(fold)

    // Which channel is open is the ViewModel's to know, and only its. This screen comes and goes with
    // the tabs, and a copy kept here once showed FIELD-NET while lines went to one unit.
    val active = state.selectedChannel
    val channels = remember(state.entries, active, state.terminalOpen) {
        Channels.list(state.entries, active, state.terminalOpen)
    }

    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var confirmClose by rememberSaveable { mutableStateOf<String?>(null) }
    // The text currently being held up as a QR burst, or null. Saveable so folding the unit
    // mid-scan does not take the code off the recipient's camera.
    var burst by rememberSaveable { mutableStateOf<String?>(null) }

    /*
     * A Box, and it is load-bearing rather than tidy.
     *
     * `CommsScreen` calls this inside a `Column(fillMaxSize())`, so anything emitted here is a COLUMN
     * CHILD. The confirmation dialog below is `fillMaxSize()` and was a sibling of the pane content,
     * which already takes the whole height -- so the dialog composed, measured to zero, and drew
     * nothing. Tapping CLOSE set the state and the screen did not move.
     *
     * That is the entire "nothing happened" report, and it is worth naming the shape: a modal that
     * is not in an overlay container is not a modal, it is another row.
     */
    Box(Modifier.fillMaxSize()) {
    if (split.isDual) {
        TwoPane(
            split = split,
            primary = {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    FieldNetStrip(viewModel = viewModel, bright = bright, dim = dim)
                    ChannelList(
                        state = state, channels = channels, active = active, bright = bright, dim = dim,
                        onSelect = viewModel::selectChannel,
                    )
                }
            },
            secondary = {
                TransmissionLog(
                    viewModel = viewModel, state = state, channelName = active,
                    bright = bright, dim = dim,
                    onRequestClose = { confirmClose = it },
                    onRequestClear = { confirmClear = true },
                    onBurst = { burst = it },
                )
            },
        )
    } else {
        Column(Modifier.fillMaxSize()) {
            FieldNetStrip(viewModel = viewModel, bright = bright, dim = dim)
            // Compact: the channel list is a horizontal selector rather than its own pane. With one
            // to four channels a row is enough, and it avoids adding a navigation layer that the
            // wide layout does not need and the Operator would then have to learn twice.
            ChannelSelectorRow(
                channels = channels, active = active, bright = bright, dim = dim,
                onSelect = viewModel::selectChannel,
            )
            TransmissionLog(
                viewModel = viewModel, state = state, channelName = active,
                bright = bright, dim = dim,
                onRequestClose = { confirmClose = it },
                onRequestClear = { confirmClear = true },
                onBurst = { burst = it },
            )
        }
    }

    confirmClose?.let { target ->
        val callsign = Channels.callsignOf(target) ?: target
        QuantumDialog(
            title = "CLOSE CHANNEL",
            // Says what happens to the messages, because that is the fact the decision turns on.
            message = "CLOSE THE CHANNEL WITH $callsign? " +
                "ITS ${Channels.messages(target, state.entries, state.terminalLines).size} MESSAGE(S) " +
                "STAY IN THE NET-WIDE LOG.",
            color = bright, dimColor = dim, font = Fonts.ChakraPetch,
        ) {
            Action("CLOSE", bright, dim, Fonts.ChakraPetch) {
                viewModel.closeChannel(target)
                confirmClose = null
            }
            Action("KEEP", bright, dim, Fonts.ChakraPetch, emphasis = ButtonEmphasis.SECONDARY) {
                confirmClose = null
            }
        }
    }

    if (confirmClear) {
        QuantumDialog(
            title = "CLEAR LOG",
            message = "ERASE ALL ${state.entries.size} SAVED MESSAGE(S) ON THIS UNIT, " +
                "UNIT CHANNELS INCLUDED? THEY CAN'T BE BROUGHT BACK.",
            color = bright, dimColor = dim, font = Fonts.ChakraPetch,
        ) {
            Action("ERASE", bright, dim, Fonts.ChakraPetch) {
                viewModel.clearLog()
                confirmClear = false
            }
            Action("KEEP", bright, dim, Fonts.ChakraPetch, emphasis = ButtonEmphasis.SECONDARY) {
                confirmClear = false
            }
        }
    }

    burst?.let { text ->
        QrBurstView(
            callsign = viewModel.callsign,
            text = text,
            bright = bright,
            dim = dim,
            onDismiss = { burst = null },
        )
    }
    }
}

/** The wide-screen channel list: one row per channel, under the roster. */
@Composable
private fun ChannelList(
    state: CommsUiState,
    channels: List<Channel>,
    active: String,
    bright: Color,
    dim: Color,
    onSelect: (String) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(
            "// CHANNELS",
            color = dim, fontFamily = Fonts.ChakraPetch, fontSize = 10.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        channels.forEach { channel ->
            val isActive = channel.name == active
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable { SoundRuntime.play(SoundCue.UI_CLUNK); onSelect(channel.name) }
                    // A dim phosphor wash and nothing else. The log already reads with a thin
                    // left-edge rule per entry, so selection is a brightness change within the
                    // active hue rather than a new colour or a filled row.
                    .background(if (isActive) bright.copy(alpha = 0.10f) else Color.Transparent)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        channel.callsign,
                        color = if (isActive) bright else dim,
                        fontFamily = Fonts.ChakraPetch,
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.weight(1f))
                    val count = Channels.messages(channel.name, state.entries, state.terminalLines).size
                    if (count > 0) {
                        Text(
                            "$count",
                            color = dim, fontFamily = Fonts.ChakraPetch, fontSize = 10.sp,
                        )
                    }
                }
                Text(
                    channel.functionLine,
                    color = dim.copy(alpha = 0.7f),
                    fontFamily = Fonts.ChakraPetch,
                    fontSize = 9.sp,
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(dim.copy(alpha = 0.3f)))
        }
    }
}

/** The compact channel selector: the same vocabulary the COMMS tab strip already uses. */
@Composable
private fun ChannelSelectorRow(
    channels: List<Channel>,
    active: String,
    bright: Color,
    dim: Color,
    onSelect: (String) -> Unit,
) {
    // Scrollable: the number of channels is decided by how many units talk to this one, so it has
    // no upper bound and must not silently clip the newest contact off the end.
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        channels.forEach { channel ->
            val isActive = channel.name == active
            Text(
                text = if (isActive) "[${channel.callsign}]" else " ${channel.callsign} ",
                color = if (isActive) bright else dim,
                fontFamily = Fonts.ChakraPetch,
                fontSize = 11.sp,
                modifier = Modifier
                    .clickable { SoundRuntime.play(SoundCue.UI_CLUNK); onSelect(channel.name) }
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(dim.copy(alpha = 0.3f)))
}

/*
 * The transmission log — the Core Apps Fix-Pass shape, unchanged.
 *
 * A single-column callsign log, NOT a Discord-style sidebar or a WhatsApp-style bubble thread. No
 * avatars, no rounded chat bubbles, no left/right alignment by sender: every entry, incoming or the
 * Operator's own outgoing transmission, sits in the same flat log with a thin left-edge phosphor
 * rule, read top-to-bottom like a radio operator's log.
 */
@Composable
private fun TransmissionLog(
    viewModel: CommsViewModel,
    state: CommsUiState,
    channelName: String,
    bright: Color,
    dim: Color,
    onRequestClose: (String) -> Unit,
    onRequestClear: () -> Unit,
    onBurst: (String) -> Unit,
) {
    val log = remember(channelName, state.entries, state.terminalLines) {
        Channels.messages(channelName, state.entries, state.terminalLines)
    }
    val callsign = Channels.callsignOf(channelName)
    val isTerminal = channelName == Channels.TERMINAL
    // The browser link is its own kind of channel: it is not a field-net peer, so it carries neither
    // the unit prefix nor the addressed-not-private warning, which would both be wrong for it.
    val isPeer = callsign != null

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (isTerminal) "TERMINAL" else callsign ?: "FIELD-NET",
                color = bright, fontFamily = Fonts.ChakraPetch, fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.weight(1f))
            // Offered only where it is allowed. The net-wide log cannot be closed -- it is the only
            // channel that can always send -- and drawing a control that would be refused is worse
            // than drawing none.
            if (isPeer) {
                Text(
                    "[ CLOSE ]",
                    color = dim, fontFamily = Fonts.ChakraPetch, fontSize = 10.sp,
                    modifier = Modifier
                        .clickable { SoundRuntime.play(SoundCue.UI_CLUNK); onRequestClose(channelName) }
                        .padding(4.dp),
                )
            } else if (!isTerminal && state.logLoaded && state.entries.isNotEmpty()) {
                Text(
                    "[ CLEAR LOG ]",
                    color = dim, fontFamily = Fonts.ChakraPetch, fontSize = 10.sp,
                    modifier = Modifier
                        .clickable { SoundRuntime.play(SoundCue.UI_CLUNK); onRequestClear() }
                        .padding(4.dp),
                )
            }
        }

        /*
         * THE WARNING CHANGED WITH THE PROTOCOL, and the new wording is the more careful one.
         *
         * It used to read "NOT A PRIVATE LINK — EVERY LINKED UNIT HEARS THIS", which was right when
         * a peer channel was a view of a broadcast. QOS2 addresses the frame, so other units now
         * decline to display it -- and it would be very easy, and wrong, to quietly drop the warning
         * on the strength of that.
         *
         * Addressing is ROUTING, not confidentiality. The radio still notifies every subscriber,
         * because BLE has no addressing of its own; other units choose not to show it, and anyone
         * running a generic BLE tool reads all of it regardless. Saying "private" would be the most
         * consequential lie this module could tell, so the line now says exactly what is true and
         * points at the thing that DOES conceal.
         */
        if (isTerminal) {
            WebTerminalPanel(viewModel = viewModel, bright = bright, dim = dim)
        }

        // Sender names on every channel, because a name is whatever the sender wrote.
        if (!isTerminal) {
            Text(
                if (isPeer) {
                    "ADDRESSED, NOT PRIVATE — OTHERS ON THE NET CAN STILL READ IT. USE CIPHER. SENDER NAME NOT VERIFIED."
                } else {
                    "OPEN AIR — ANYONE NEARBY CAN READ THIS. SENDER NAMES ARE NOT VERIFIED."
                },
                color = if (isPeer) Phosphor.Warn else dim,
                fontFamily = Fonts.ChakraPetch, fontSize = 9.sp,
                modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 6.dp),
            )
        }
        state.logFault?.takeIf { !isTerminal }?.let {
            Text(
                it,
                color = Phosphor.Warn, fontFamily = Fonts.ChakraPetch, fontSize = 9.sp,
                modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 6.dp),
            )
        }
        if (state.logFull && !isTerminal) {
            Text(
                "LOG FULL — THE OLDEST MESSAGES ARE DROPPED AS NEW ONES COME",
                color = dim, fontFamily = Fonts.ChakraPetch, fontSize = 9.sp,
                modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 6.dp),
            )
        }

        if (log.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    when {
                        !isTerminal && !state.logLoaded -> "READING SAVED LOG — PLEASE STANDBY"
                        isTerminal -> "NO BROWSER HAS TRANSMITTED YET"
                        isPeer -> "NO TRAFFIC ON THIS CHANNEL"
                        else -> "NO TRAFFIC ON THE FIELD NET"
                    },
                    color = dim, fontFamily = Fonts.ChakraPetch, fontSize = 11.sp,
                )
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
                state = rememberLogPosition(channelName, log),
            ) {
                items(log, key = { it.id }) { tx ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .padding(vertical = 6.dp)
                    ) {
                        Box(
                            Modifier
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(dim.copy(alpha = 0.5f))
                        )
                        Column(Modifier.padding(start = 8.dp)) {
                            Text(
                                text = "[${LogClock.stamp(tx.timeMs)}] ${if (tx.outgoing) "> " else ""}${tx.from}" +
                                    // Without this an addressed line in the net-wide log looks as if
                                    // everyone had been told.
                                    if (tx.to != FieldLink.BROADCAST) " → ${tx.to}" else "",
                                color = dim,
                                fontFamily = Fonts.ChakraPetch,
                                fontSize = 10.sp
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = tx.text,
                                color = if (tx.outgoing) bright.copy(alpha = 0.85f) else bright,
                                fontFamily = Fonts.ChakraPetch,
                                fontSize = 13.sp
                            )
                            tx.delivery?.let { DeliveryLine(tx, it, dim) { viewModel.sendAgain(tx.id) } }
                        }
                    }
                }
            }
        }

        state.notice?.takeIf { !isTerminal }?.let {
            Text(
                it,
                color = Phosphor.Warn, fontFamily = Fonts.ChakraPetch, fontSize = 10.sp,
                modifier = Modifier.padding(horizontal = 16.dp).padding(top = 6.dp),
            )
        }
        // Beside the box, so where a line goes is never something to remember.
        Text(
            when {
                isTerminal -> "TO: BROWSER"
                callsign != null -> "TO: $callsign"
                else -> "TO: ALL UNITS"
            },
            color = dim, fontFamily = Fonts.ChakraPetch, fontSize = 9.sp,
            modifier = Modifier.padding(horizontal = 16.dp).padding(top = 6.dp),
        )

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("> ", color = bright, fontFamily = Fonts.ChakraPetch, fontSize = 13.sp)
            BasicTextField(
                value = state.currentInput,
                onValueChange = viewModel::updateInput,
                textStyle = TextStyle(color = bright, fontFamily = Fonts.ChakraPetch, fontSize = 13.sp),
                modifier = Modifier.weight(1f),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(bright)
            )
            /*
             * BURST sits beside SEND because they are the same act down two different transports,
             * and the Operator chooses by who they are talking to rather than by opening a mode:
             * SEND goes over the radio to units running QuantumOS, BURST is held up to anyone with
             * a camera and nothing installed.
             *
             * Offered only when there is something to encode. A control that would produce an empty
             * code is a control that appears broken.
             */
            val draft = state.currentInput.trim()
            if (draft.isNotEmpty()) {
                Text(
                    text = "[BURST]",
                    color = dim,
                    fontFamily = Fonts.ChakraPetch,
                    fontSize = 11.sp,
                    modifier = Modifier.clickable { SoundRuntime.play(SoundCue.UI_CLUNK); onBurst(draft) }.padding(start = 8.dp)
                )
            }
            Text(
                text = "[SEND]",
                color = bright,
                fontFamily = Fonts.ChakraPetch,
                fontSize = 11.sp,
                modifier = Modifier
                    .clickable { SoundRuntime.play(SoundCue.KEY_TICK); viewModel.sendMessage(channelName) }
                    .padding(start = 8.dp)
            )
        }
    }
}

/** What became of a sent message, and SEND AGAIN when someone doesn't have it. */
@Composable
private fun DeliveryLine(tx: LogEntry, delivery: Delivery, dim: Color, onSendAgain: () -> Unit) {
    val trouble = delivery.canSendAgain
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            delivery.line(tx.to),
            color = if (trouble) Phosphor.Warn else dim,
            fontFamily = Fonts.ChakraPetch,
            fontSize = 9.sp,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (trouble) {
            Text(
                "[SEND AGAIN]",
                color = dim,
                fontFamily = Fonts.ChakraPetch,
                fontSize = 10.sp,
                modifier = Modifier
                    .clickable { SoundRuntime.play(SoundCue.KEY_TICK); onSendAgain() }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}

/**
 * Opens a channel at its newest message and follows new ones, but leaves an Operator who has scrolled
 * back to read where they are.
 */
@Composable
private fun rememberLogPosition(channelName: String, log: List<LogEntry>): LazyListState {
    val position = rememberLazyListState()
    var shown by remember { mutableStateOf<String?>(null) }
    val newest = log.lastOrNull()
    LaunchedEffect(channelName, newest?.id) {
        if (newest == null) return@LaunchedEffect
        val seen = position.layoutInfo
        val atEnd = (seen.visibleItemsInfo.lastOrNull()?.index ?: 0) >= seen.totalItemsCount - 2
        if (shown != channelName || atEnd || newest.outgoing) position.scrollToItem(log.lastIndex)
        shown = channelName
    }
    return position
}
