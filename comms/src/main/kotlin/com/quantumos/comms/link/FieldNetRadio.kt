package com.quantumos.comms.link

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import com.quantumos.core.FieldCallsign
import com.quantumos.core.FieldLink
import com.quantumos.core.FieldLinkReassembler
import com.quantumos.core.FieldTransmission
import com.quantumos.core.LinkEvent
import com.quantumos.core.RejectReason
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

/*
 * FIELD NET — the BLE GATT radio. The protocol is in `:core/FieldLink.kt`; this is the part that
 * cannot be unit-tested and therefore has as little judgement in it as possible.
 *
 * BOTH ROLES AT ONCE, AND THAT IS NOT REDUNDANCY. Two QuantumOS units are symmetric: each has to be
 * findable and each has to find. But the far end is not always another unit — the only cross-platform
 * peer available for testing is a generic BLE utility on iOS or a laptop, and those are always
 * CENTRALS. So:
 *
 *   * **As peripheral** we advertise the service and host it. A peer WRITES a transmission into the
 *     inbound characteristic, and SUBSCRIBES to the outbound one to hear ours. That is the whole
 *     interface a generic tool needs, and it needs no code on the other side.
 *   * **As central** we scan for the same service, connect, and write into the far unit's inbound
 *     characteristic. That is how two QuantumOS units talk without either being "the server".
 *
 * Outgoing traffic therefore goes out BOTH ways — notified to subscribed centrals and written to
 * connected peripherals — because those are two different sets of peers, not two routes to one.
 *
 * SILENT FAILURE IS THE ENEMY HERE MORE THAN ANYWHERE. Phase 32's finding was that every module's
 * hard bug was something that did not throw: a `.m3u` that was really `.m3u8`, a cleartext stream
 * refused before the network, a SAF cache empty after cold start. BLE is worse than any of them —
 * a missing runtime permission makes `startScan` return silently, a disabled adapter makes the
 * scanner null, and an emulator has no advertiser at all. Every one of those looks identical from
 * outside: nothing happens. So this class reports a REASON for not being up, always, and
 * `FieldNetStatus` has no value that means "off for reasons unknown".
 */

/** Why the net is or is not up. Ordered roughly from "nothing we can do" to "running". */
enum class FieldNetStatus {
    /** Never started, or deliberately stopped by the Operator. */
    STOWED,

    /** No Bluetooth hardware at all. Common on emulators. */
    NO_RADIO,

    /** The adapter exists and is switched off. The Operator can fix this. */
    RADIO_OFF,

    /** Runtime permissions not granted. The Operator can fix this. */
    NO_CLEARANCE,

    /**
     * The radio cannot advertise, so this unit can receive but can never be FOUND.
     *
     * A real and specific state, not a failure: plenty of chipsets support central-only BLE, and
     * every emulator does. Reported rather than folded into a generic error because it changes what
     * the Operator should do — pair from the other end.
     */
    LISTEN_ONLY,

    /** Advertising and scanning. */
    ON_NET,
}

/** A far end this unit can see. */
data class FieldPeer(
    val address: String,
    val callsign: String,
    val rssi: Int,
    /** True once a GATT connection is up and the characteristics are known. */
    val linked: Boolean,
)

data class FieldNetState(
    val status: FieldNetStatus = FieldNetStatus.STOWED,
    val callsign: String = FieldCallsign.UNSET,
    val peers: List<FieldPeer> = emptyList(),
    /**
     * One terse line saying what is actually wrong, or null when [status] is self-explanatory.
     *
     * The house rule from Phase 32: an absent source is a state to REPORT, not a blank to leave.
     */
    val detail: String? = null,
) {
    val linkedCount: Int get() = peers.count { it.linked }
}

/**
 * The radio.
 *
 * Not an Android `Service`: the field net is only live while COMMS is open. A background BLE net
 * would advertise the Operator's presence continuously, which is the opposite of what a field tool
 * should do, and it would burn the battery this OS treats as vitality.
 */
class FieldNetRadio(
    private val context: Context,
    /** Called on the main thread with every complete transmission, and with anything worth logging. */
    private val onReceive: (FieldTransmission) -> Unit,
    private val onLog: (String) -> Unit,
) {

    private val _state = MutableStateFlow(FieldNetState())
    val state: StateFlow<FieldNetState> = _state.asStateFlow()

    private val serviceUuid = UUID.fromString(FieldLink.SERVICE_UUID)
    private val inboundUuid = UUID.fromString(FieldLink.CHAR_INBOUND_UUID)
    private val outboundUuid = UUID.fromString(FieldLink.CHAR_OUTBOUND_UUID)
    private val callsignUuid = UUID.fromString(FieldLink.CHAR_CALLSIGN_UUID)
    private val cccdUuid = UUID.fromString(FieldLink.CCCD_UUID)

    private val reassembler = FieldLinkReassembler()
    private var msgId = 0

    private val manager: BluetoothManager? =
        ContextCompat.getSystemService(context, BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? = manager?.adapter

    private var gattServer: BluetoothGattServer? = null
    private var outboundChar: BluetoothGattCharacteristic? = null

    /** Centrals subscribed to our outbound characteristic — generic BLE tools land here. */
    private val subscribers = mutableSetOf<BluetoothDevice>()

    /** Peripherals we connected to as central — other QuantumOS units land here. */
    private val clients = mutableMapOf<String, BluetoothGatt>()

    /** Negotiated MTU per peer address. Absent means "not negotiated yet", i.e. the 23-byte default. */
    private val mtus = mutableMapOf<String, Int>()

    /** True once the GATT service is actually registered, not merely submitted. */
    private var serviceReady = false

    /*
     * THE GATT OPERATION QUEUE, AND WHY EVERYTHING NEEDED ONE.
     *
     * BLE permits exactly ONE outstanding GATT operation per connection. The first cut of this class
     * sent a chunked transmission with a plain `chunks.forEach { write(it) }`, which means every
     * chunk after the first was issued while the previous one was still in flight and was dropped on
     * the floor. No exception, no error callback -- the stack simply refuses the request and returns
     * false, which nothing was reading. A single-chunk message would appear to work; anything longer
     * would arrive as its own first 20 bytes and nothing else.
     *
     * That is the defining property of this whole subsystem's failure mode, hit again: it does not
     * throw, and from outside it looks exactly like being out of range.
     *
     * So operations are queued and drained one at a time, each one released by its own completion
     * callback (`onCharacteristicWrite` for a client write, `onNotificationSent` for a server
     * notify). A stalled operation cannot wedge the queue forever -- `drain` is also kicked on
     * disconnect, and a queue that outgrows the cap is dropped with a log line rather than growing
     * without bound.
     */
    private val pending = ArrayDeque<() -> Boolean>()
    private var inFlight = false

    /*
     * THE WEDGE, AND WHY THE NET WORKED EXACTLY ONCE (Fold 6, Checkpoint beta).
     *
     * The Director reported that two-way traffic with the laptop succeeded ONCE only -- not never,
     * which is the shape of a wiring bug, but once, which is the shape of a latch. It was one.
     *
     * `inFlight` is a single latch across the whole radio, set when an operation is issued and
     * cleared by that operation completion callback. Three separate ways existed for a completion
     * callback never to arrive, and every one of them left the latch set FOREVER: the queue would
     * accept frames, never drain them, and `transmit` would go on returning true. The panel says the
     * net is open, the peer is listed as linked, and nothing moves. Precisely the silent failure
     * this class own header calls the enemy here more than anywhere.
     *
     *   1. **A peer that disconnects mid-operation.** A notify in flight to a central that walks out
     *      of range gets no `onNotificationSent`. The queue own comment claimed that drain is also
     *      kicked on disconnect -- it says so a few lines above. NOTHING IN EITHER
     *      `onConnectionStateChange` EVER CALLED IT. The safeguard was documented and never written,
     *      which is worse than absent: it stopped anyone looking.
     *
     *   2. **Discovery operations that bypassed the queue but completed through it.**
     *      `onServicesDiscovered` fired `writeDescriptor` and `readCharacteristic` back to back,
     *      directly. BLE permits one outstanding operation per connection, so the second was refused
     *      outright -- which is why a peer could sit on the pending-callsign ellipsis. Worse, the
     *      descriptor `onDescriptorWrite` then called `operationComplete()` for an operation the
     *      queue never issued, releasing whatever WAS in flight and letting the next frame go out on
     *      top of it. Two bugs pointing opposite ways: one op that never completes, one completion
     *      with no op.
     *
     *   3. **A callback that returned before releasing.** `onCharacteristicRead` returned early on a
     *      non-callsign read or a non-success status without clearing the latch.
     *
     * The fixes are those three, plus a watchdog. EVERY GATT operation now goes through this queue
     * -- MTU request, service discovery, descriptor write, callsign read, notify, write -- so
     * "issued" and "completed" are the same set. Every completion path releases exactly once.
     * Disconnect drains. And because BLE will always find a fourth way not to call back, an
     * operation still outstanding after [OP_TIMEOUT_MS] releases itself and says so in the log.
     *
     * The watchdog is not a substitute for the other three. It is the admission that a radio own
     * liveness cannot be proven from inside the radio.
     */

    /** Rises with every issued operation, so a late callback cannot release a newer one. */
    private var opToken = 0

    private val main = Handler(Looper.getMainLooper())

    /*
     * ONE THREAD OWNS ALL OF IT.
     *
     * `pending`, `inFlight`, `subscribers`, `clients` and `mtus` are plain unsynchronised
     * collections, and GATT callbacks arrive on a BINDER thread while `transmit` is called from the
     * UI. That is a data race on every one of them: iterating `subscribers` while the stack is
     * adding one is a ConcurrentModificationException in the middle of a transmission, and a latch
     * written on one thread is not guaranteed to be seen on another AT ALL -- a second, subtler way
     * to wedge exactly as above.
     *
     * Every callback body is therefore posted to the main looper before it touches anything. Not a
     * lock: a lock would make the state safe and leave the ORDERING between a disconnect and an
     * in-flight completion undefined, and ordering is the thing that matters here.
     */
    private fun onRadioThread(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    private fun enqueue(op: () -> Boolean) = onRadioThread {
        if (pending.size >= MAX_QUEUED_OPS) {
            // Reported, not silently discarded: a full queue means the link is far slower than the
            // Operator is typing, and that is worth knowing.
            onLog("Field net: transmit queue full, dropping the oldest frame.")
            pending.removeFirstOrNull()
        }
        pending.addLast(op)
        drain()
    }

    private fun drain() {
        if (inFlight) return
        while (pending.isNotEmpty()) {
            val op = pending.removeFirst()
            inFlight = true
            opToken += 1
            // An operation the stack refuses outright never gets a completion callback, so it must
            // not leave the queue wedged -- release immediately and move on to the next.
            if (runCatching { op() }.getOrDefault(false)) {
                armWatchdog(opToken)
                return
            }
            inFlight = false
        }
    }

    /**
     * Release an operation the stack accepted and then never reported on.
     *
     * Tokened, so a completion arriving at the same moment as the timeout cannot release the
     * operation AFTER it -- the exact double-release that bug 2 above was.
     */
    private fun armWatchdog(token: Int) {
        main.postDelayed({
            if (inFlight && opToken == token) {
                onLog("Field net: a frame timed out unacknowledged; the link may be gone.")
                inFlight = false
                drain()
            }
        }, OP_TIMEOUT_MS)
    }

    private fun operationComplete() = onRadioThread {
        inFlight = false
        drain()
    }

    /** A peer went away. Whatever was outstanding to it is never completing. */
    private fun releaseForDisconnect(address: String) = onRadioThread {
        if (inFlight) {
            onLog("Field net: $address dropped mid-frame; releasing the transmit queue.")
            inFlight = false
        }
        drain()
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Lifecycle
    // ─────────────────────────────────────────────────────────────────────────────

    val requiredPermissions: Array<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN,
        )
    } else {
        // Unreachable at minSdk 33; kept so the array is never empty if the floor ever moves down.
        arrayOf(Manifest.permission.BLUETOOTH, Manifest.permission.BLUETOOTH_ADMIN)
    }

    fun hasClearance(): Boolean = requiredPermissions.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    /** Recheck the preconditions and report, without starting anything. */
    fun survey(callsign: String) {
        val cs = FieldCallsign.normalise(callsign)
        val blocked = blockedReason()
        _state.update { it.copy(callsign = cs, status = blocked?.first ?: it.status, detail = blocked?.second) }
    }

    private fun blockedReason(): Pair<FieldNetStatus, String>? = when {
        adapter == null -> FieldNetStatus.NO_RADIO to "NO BLUETOOTH RADIO ON THIS UNIT"
        !hasClearance() -> FieldNetStatus.NO_CLEARANCE to "NEARBY-DEVICE CLEARANCE NOT GRANTED"
        !adapter.isEnabled -> FieldNetStatus.RADIO_OFF to "BLUETOOTH RADIO IS POWERED DOWN"
        else -> null
    }

    @SuppressLint("MissingPermission")   // every path is gated on hasClearance() above
    fun open(callsign: String) {
        val cs = FieldCallsign.normalise(callsign)
        _state.update { it.copy(callsign = cs) }

        blockedReason()?.let { (status, detail) ->
            _state.update { it.copy(status = status, detail = detail, peers = emptyList()) }
            onLog("FIELD NET UNAVAILABLE: $detail")
            return
        }

        /*
         * THE "REGISTERING" STATE IS SET BEFORE THE SERVER STARTS, and the order is load-bearing.
         *
         * `addService` is asynchronous and `onServiceAdded` arrives on a binder thread. With this
         * update AFTER `startServer`, a fast registration could complete -- calling
         * `beginAdvertising`, which publishes ON_NET -- and then this line would overwrite it back
         * to LISTEN_ONLY with "REGISTERING SERVICE" still showing, while the radio was in fact
         * advertising perfectly well. A status stuck one step behind reality, on the one surface
         * whose entire job is to report reality.
         *
         * Setting it first means the only writer after registration is `beginAdvertising`.
         *
         * Status still starts at LISTEN_ONLY and is only upgraded once the advertiser has actually
         * accepted. Claiming ON_NET up front and correcting it later is what the first cut did, and
         * a status that is briefly wrong is a status the Operator cannot trust.
         */
        _state.update {
            it.copy(status = FieldNetStatus.LISTEN_ONLY, detail = "REGISTERING SERVICE\u2026")
        }
        onLog("Field net opening as $cs.")

        startServer(cs)
        startScanning()

        // If the server could not be opened at all there is no onServiceAdded coming.
        if (gattServer == null) {
            _state.update { it.copy(detail = "GATT SERVER UNAVAILABLE — RECEIVE ONLY") }
        }
    }

    @SuppressLint("MissingPermission")
    fun close() {
        runCatching { if (hasClearance()) adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
        runCatching { if (hasClearance()) adapter?.bluetoothLeAdvertiser?.stopAdvertising(advertiseCallback) }
        clients.values.forEach { runCatching { it.close() } }
        clients.clear()
        subscribers.clear()
        mtus.clear()
        pending.clear()
        inFlight = false
        // Any armed watchdog is tokened against an operation that no longer exists; bumping the
        // token here means a timer already in the looper queue cannot touch a reopened net.
        opToken += 1
        serviceReady = false
        reassembler.reset()
        runCatching { gattServer?.close() }
        gattServer = null
        outboundChar = null
        _state.update { it.copy(status = FieldNetStatus.STOWED, peers = emptyList(), detail = null) }
        onLog("Field net stowed.")
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Peripheral role — be findable, be written to
    // ─────────────────────────────────────────────────────────────────────────────

    @SuppressLint("MissingPermission")
    private fun startServer(callsign: String) {
        if (gattServer != null) return
        val server = manager?.openGattServer(context, serverCallback) ?: run {
            onLog("Field net: GATT server refused to open.")
            return
        }

        val service = BluetoothGattService(serviceUuid, BluetoothGattService.SERVICE_TYPE_PRIMARY)

        // WRITE_NO_RESPONSE as well as WRITE: a generic BLE tool offers whichever the characteristic
        // declares, and unacknowledged writes are markedly faster over a chunked message. Both are
        // accepted so the peer picks.
        val inbound = BluetoothGattCharacteristic(
            inboundUuid,
            BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
            BluetoothGattCharacteristic.PERMISSION_WRITE,
        )

        val outbound = BluetoothGattCharacteristic(
            outboundUuid,
            BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ,
        ).apply {
            addDescriptor(
                BluetoothGattDescriptor(
                    cccdUuid,
                    BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE,
                )
            )
        }

        // Readable identity, so a peer can label the link before any traffic flows. This is what
        // makes a generic BLE tool show "HQ-6" rather than a MAC address.
        val sign = BluetoothGattCharacteristic(
            callsignUuid,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ,
        ).apply { value = callsign.toByteArray(Charsets.UTF_8) }

        service.addCharacteristic(inbound)
        service.addCharacteristic(outbound)
        service.addCharacteristic(sign)
        server.addService(service)

        gattServer = server
        outboundChar = outbound
    }

    private val serverCallback = object : BluetoothGattServerCallback() {

        @SuppressLint("MissingPermission")
        override fun onServiceAdded(status: Int, service: BluetoothGattService) {
            // Registration is ASYNCHRONOUS. Advertising used to start the moment `addService` was
            // called, so a peer that connected quickly could discover an empty service list and see
            // a device with nothing on it. Advertising now waits for this.
            serviceReady = status == BluetoothGatt.GATT_SUCCESS
            if (!serviceReady) {
                onLog("Field net: GATT service registration failed (status $status).")
                _state.update { it.copy(detail = "GATT SERVICE REGISTRATION FAILED") }
                return
            }
            beginAdvertising()
        }

        /*
         * A GATT SERVER MUST ANSWER READS ITSELF.
         *
         * Setting `characteristic.value` does nothing for a server -- that field is the CLIENT-side
         * cache. Without this override the stack never replies, and the peer's read simply times
         * out. The callsign characteristic exists so a generic BLE tool can label the link before
         * any traffic flows, and it could never once have been read; it was step 3 of this project's
         * own written test procedure and it was dead on arrival.
         */
        @SuppressLint("MissingPermission")
        override fun onCharacteristicReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            characteristic: BluetoothGattCharacteristic,
        ) {
            val payload = when (characteristic.uuid) {
                callsignUuid -> _state.value.callsign.toByteArray(Charsets.UTF_8)
                // Reading the outbound characteristic is not how traffic flows -- it is notified --
                // but a tool that reads it should get something meaningful rather than a timeout.
                outboundUuid -> "${FieldLink.PROTOCOL} READY".toByteArray(Charsets.UTF_8)
                else -> ByteArray(0)
            }
            val slice =
                if (offset <= 0) payload
                else if (offset < payload.size) payload.copyOfRange(offset, payload.size)
                else ByteArray(0)
            gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, slice)
        }

        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            operationComplete()
        }

        /*
         * MTU IS NEGOTIATED ONCE PER CONNECTION AND THE SERVER IS TOLD, NOT ASKED.
         *
         * Kept as its own note because the ordering bites: a central that raises the MTU does so
         * AFTER connecting, so the first frames out to a brand-new subscriber may still be chunked
         * at the 23-byte default. That is correct -- undersized chunks reassemble fine, oversized
         * ones are truncated by the stack with no error at all.
         */

        @SuppressLint("MissingPermission")
        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray,
        ) {
            if (responseNeeded) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, null)
            }
            if (characteristic.uuid != inboundUuid) return
            ingest(device.address, value)
        }

        @SuppressLint("MissingPermission")
        override fun onDescriptorWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray,
        ) {
            if (descriptor.uuid == cccdUuid) {
                val on = value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                onRadioThread {
                    if (on) subscribers += device else subscribers -= device
                }
                onLog(
                    if (on) "Field net: ${device.address} is listening."
                    else "Field net: ${device.address} stopped listening."
                )
            }
            if (responseNeeded) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, null)
            }
        }

        override fun onMtuChanged(device: BluetoothDevice, mtu: Int) = onRadioThread {
            mtus[device.address] = mtu
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            if (newState != BluetoothProfile.STATE_DISCONNECTED) return
            onRadioThread {
                subscribers -= device
                mtus -= device.address
                markUnlinked(device.address)
                // A notify in flight to this central is never going to be acknowledged. This is the
                // release the queue own comment promised and never had.
                releaseForDisconnect(device.address)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun beginAdvertising() {
        val ok = startAdvertising()
        _state.update {
            it.copy(
                status = if (ok) FieldNetStatus.ON_NET else FieldNetStatus.LISTEN_ONLY,
                detail = if (ok) null else "RADIO CANNOT ADVERTISE — LINK FROM THE FAR END",
            )
        }
        onLog(
            if (ok) "Field net open as ${_state.value.callsign}. Advertising and scanning."
            else "Field net listening as ${_state.value.callsign}. Cannot advertise; link from the far end."
        )
    }

    @SuppressLint("MissingPermission")
    private fun startAdvertising(): Boolean {
        val advertiser = adapter?.bluetoothLeAdvertiser ?: run {
            // NOT an error. Central-only chipsets and every emulator land here, and the difference
            // between "cannot advertise" and "is broken" is the difference between an Operator who
            // links from the other end and one who thinks the feature does not work.
            onLog("Field net: this radio has no advertiser (central-only).")
            return false
        }

        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .setConnectable(true)
            .build()

        // The service UUID alone. A BLE advertisement is 31 bytes and a 128-bit UUID is 16 of them,
        // so the device name is deliberately NOT included -- with it the packet overflows and the
        // advertisement is rejected outright with ADVERTISE_FAILED_DATA_TOO_LARGE. The callsign
        // travels in its own readable characteristic instead, which is why that characteristic
        // exists.
        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .addServiceUuid(ParcelUuid(serviceUuid))
            .build()

        return runCatching {
            advertiser.startAdvertising(settings, data, advertiseCallback)
            true
        }.getOrElse {
            onLog("Field net: advertising refused (${it.message}).")
            false
        }
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartFailure(errorCode: Int) {
            val why = when (errorCode) {
                ADVERTISE_FAILED_DATA_TOO_LARGE -> "advertisement payload too large"
                ADVERTISE_FAILED_TOO_MANY_ADVERTISERS -> "no advertising slots free"
                ADVERTISE_FAILED_ALREADY_STARTED -> "already advertising"
                ADVERTISE_FAILED_INTERNAL_ERROR -> "internal radio error"
                ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> "this radio cannot advertise"
                else -> "error $errorCode"
            }
            // Asynchronous, so it lands AFTER open() has already reported ON_NET. Correct the state
            // rather than leaving a claim that turned out to be false.
            _state.update {
                it.copy(status = FieldNetStatus.LISTEN_ONLY, detail = "NOT ADVERTISING — ${why.uppercase()}")
            }
            onLog("Field net: advertising failed — $why.")
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Central role — find, connect, write
    // ─────────────────────────────────────────────────────────────────────────────

    @SuppressLint("MissingPermission")
    private fun startScanning() {
        val scanner = adapter?.bluetoothLeScanner ?: run {
            onLog("Field net: no scanner available.")
            return
        }
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(serviceUuid)).build()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_BALANCED)
            .build()
        runCatching { scanner.startScan(listOf(filter), settings, scanCallback) }
            .onFailure { onLog("Field net: scan refused (${it.message}).") }
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val address = result.device.address
            val known = _state.value.peers.any { it.address == address }
            _state.update { s ->
                val peers = if (known) {
                    s.peers.map { if (it.address == address) it.copy(rssi = result.rssi) else it }
                } else {
                    s.peers + FieldPeer(address, PENDING_CALLSIGN, result.rssi, linked = false)
                }
                s.copy(peers = peers.sortedByDescending { it.rssi })
            }
            if (!known) connect(result.device)
        }

        override fun onScanFailed(errorCode: Int) {
            onLog("Field net: scan failed (error $errorCode).")
            _state.update { it.copy(detail = "SCAN FAILED — ERROR $errorCode") }
        }
    }

    @SuppressLint("MissingPermission")
    private fun connect(device: BluetoothDevice) = onRadioThread {
        if (clients.containsKey(device.address)) return@onRadioThread
        clients[device.address] = device.connectGatt(context, false, clientCallback)
    }

    private val clientCallback = object : BluetoothGattCallback() {

        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    // Ask for the largest MTU the spec allows. Whatever comes back is what the
                    // chunker is told; the default of 23 is survivable but slow.
                    //
                    // Through the queue like everything else: this is a GATT operation and it
                    // occupies the one outstanding slot exactly as a write does. Issuing it
                    // directly is how the connect path used to collide with a transmit already
                    // under way to another peer.
                    enqueue { gatt.requestMtu(FieldLink.MAX_CHUNK_BYTES + 5) }
                }
                BluetoothProfile.STATE_DISCONNECTED -> onRadioThread {
                    clients.remove(gatt.device.address)?.let { runCatching { it.close() } }
                    mtus -= gatt.device.address
                    markUnlinked(gatt.device.address)
                    releaseForDisconnect(gatt.device.address)
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            onRadioThread { mtus[gatt.device.address] = mtu }
            operationComplete()             // releases the requestMtu above
            enqueue { gatt.discoverServices() }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            operationComplete()             // releases the discoverServices above
            val service = gatt.getService(serviceUuid) ?: run {
                // Scanned on our service filter and then does not have it. Nothing to do with this
                // peer; drop it rather than leaving a link that can never carry anything.
                runCatching { gatt.disconnect() }
                return
            }

            /*
             * THESE TWO USED TO BE FIRED BACK TO BACK, DIRECTLY, AND THE SECOND ONE ALWAYS LOST.
             *
             * One outstanding GATT operation per connection is the whole rule. A descriptor write
             * immediately followed by a characteristic read means the read is refused by the stack
             * -- silently, by return value -- so the peer sat on the pending-callsign ellipsis and
             * the reason was invisible. Queued, they run in order, each released by its own
             * callback.
             */

            // Subscribe to their outbound so a far unit notifications reach us too, not only its
            // writes. Two units each end up with a write path and a notify path; either alone works.
            service.getCharacteristic(outboundUuid)?.let { ch ->
                gatt.setCharacteristicNotification(ch, true)   // local only; not a GATT operation
                ch.getDescriptor(cccdUuid)?.let { d ->
                    enqueue {
                        @Suppress("DEPRECATION")
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            gatt.writeDescriptor(
                                d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                            ) == BluetoothStatusCodes.SUCCESS
                        } else {
                            d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                            gatt.writeDescriptor(d)
                        }
                    }
                }
            }

            // Read their callsign so the peer list shows an identity rather than a MAC address.
            service.getCharacteristic(callsignUuid)?.let { ch ->
                enqueue { gatt.readCharacteristic(ch) }
            }

            markLinked(gatt.device.address)
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int,
        ) {
            // Released FIRST and unconditionally. This used to return early on a non-callsign
            // read or a non-success status, and every one of those returns left the queue latched
            // shut for the rest of the session.
            operationComplete()
            if (characteristic.uuid != callsignUuid || status != BluetoothGatt.GATT_SUCCESS) return
            val cs = FieldCallsign.normalise(String(value, Charsets.UTF_8))
            _state.update { s ->
                s.copy(peers = s.peers.map {
                    if (it.address == gatt.device.address) it.copy(callsign = cs) else it
                })
            }
            onLog("Field net: link established with $cs.")
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            if (characteristic.uuid == outboundUuid) ingest(gatt.device.address, value)
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            // Releases the queue. Without this every chunk after the first was dropped.
            if (status != BluetoothGatt.GATT_SUCCESS) {
                onLog("Field net: a frame failed to send (status $status).")
            }
            operationComplete()
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            operationComplete()
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // Traffic
    // ─────────────────────────────────────────────────────────────────────────────

    /**
     * Feed one raw GATT payload through the protocol, reporting anything that is not usable.
     *
     * ON THE RADIO THREAD, like everything else that touches state. This arrives on a binder thread
     * from two different callbacks, and it mutates the reassembler -- a peer sending two chunks fast
     * enough to overlap was corrupting a partial transmission with no error anywhere. It also calls
     * `onReceive`, whose contract in this class own constructor doc says "on the main thread"; it
     * was not, and every module downstream of it assumes it is.
     */
    private fun ingest(peerAddress: String, value: ByteArray) = onRadioThread {
        val chunk = String(value, Charsets.UTF_8)
        when (val event = reassembler.accept(peerAddress, chunk, System.currentTimeMillis())) {
            is LinkEvent.Received -> onReceive(event.tx)
            is LinkEvent.Partial -> Unit    // ordinary; not worth a log line per chunk
            is LinkEvent.Rejected -> when (event.reason) {
                // Another app writing to us, and a duplicate write retry, are both normal noise on a
                // shared radio. Logging them would drown the real ones.
                RejectReason.NOT_A_FRAME, RejectReason.DUPLICATE -> Unit
                RejectReason.WRONG_PROTOCOL ->
                    onLog("Field net: a unit on an incompatible protocol tried to transmit.")
                RejectReason.MALFORMED_HEADER, RejectReason.MALFORMED_BODY ->
                    onLog("Field net: malformed frame from $peerAddress discarded.")
                RejectReason.STALE ->
                    onLog("Field net: an incomplete transmission from $peerAddress expired.")
            }
        }
    }

    /**
     * Transmit to every peer that can hear us.
     *
     * Returns false when there is nobody to transmit TO, so the caller can say so rather than
     * appending a message to the log that went nowhere.
     */
    @SuppressLint("MissingPermission")
    fun transmit(text: String, recipient: String = FieldLink.BROADCAST): Boolean {
        if (!hasClearance()) return false
        // Snapshotted before anything else touches them: these are the radio-thread collections and
        // this call comes off the UI, which is the same thread, but a snapshot makes the read
        // explicit rather than incidental.
        val listeners = subscribers.toList()
        val linked = clients.values.toList()
        if (listeners.isEmpty() && linked.isEmpty()) return false

        // The recipient rides in the frame; the RADIO still sends to everyone, because BLE has no
        // addressing of its own. That is the honest shape and the UI says so: addressing routes,
        // it does not conceal.
        val tx = FieldTransmission(_state.value.callsign, text, recipient)
        msgId = (msgId + 1) % FieldLink.MSG_ID_WRAP

        // Chunk per peer: MTUs are negotiated per connection, and sending everyone the smallest
        // peer's chunks would slow every link down to the worst one on the net. Every frame goes
        // through the queue -- see its comment for what firing them in a loop actually did.
        listeners.forEach { device ->
            val ch = outboundChar ?: return@forEach
            FieldLink.chunkTransmission(tx, msgId, FieldLink.payloadForMtu(mtuFor(device.address)))
                .forEach { chunk ->
                    val bytes = chunk.toByteArray(Charsets.UTF_8)
                    enqueue {
                        @Suppress("DEPRECATION")
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            gattServer?.notifyCharacteristicChanged(device, ch, false, bytes) ==
                                BluetoothStatusCodes.SUCCESS
                        } else {
                            ch.value = bytes
                            gattServer?.notifyCharacteristicChanged(device, ch, false) == true
                        }
                    }
                }
        }

        linked.forEach { gatt ->
            val ch = gatt.getService(serviceUuid)?.getCharacteristic(inboundUuid) ?: return@forEach
            FieldLink.chunkTransmission(tx, msgId, FieldLink.payloadForMtu(mtuFor(gatt.device.address)))
                .forEach { chunk ->
                    val bytes = chunk.toByteArray(Charsets.UTF_8)
                    enqueue {
                        @Suppress("DEPRECATION")
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            gatt.writeCharacteristic(
                                ch, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                            ) == BluetoothStatusCodes.SUCCESS
                        } else {
                            ch.value = bytes
                            ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                            gatt.writeCharacteristic(ch)
                        }
                    }
                }
        }
        return true
    }

    /*
     * WHAT THIS RADIO CAN ACTUALLY DO, in one line.
     *
     * The first hardware outing produced "I opened the net and nothing happened", and there was no
     * way for the Operator -- or for me -- to tell which of half a dozen things that meant: no
     * advertiser, service not registered, nobody in range, or a peer tool that could not scan. Every
     * one of those looks identical from the panel.
     *
     * This is the answer to that. It is deliberately terse and deliberately factual: capabilities
     * the radio reports about itself, plus live counts. No interpretation.
     */
    fun radioReport(): String {
        val a = adapter ?: return "NO BLUETOOTH RADIO"
        val parts = mutableListOf<String>()

        /*
         * THE NET'S OWN STATUS COMES FIRST, and its absence was a real defect.
         *
         * The first version of this report listed capabilities and counts and never said whether the
         * net was actually OPEN. The Director sent back "radio on / cleared / can advertise / service
         * down / 0 listening / 0 linked" straight after a SUCCESSFUL laptop session, and there was no
         * way to tell from it whether that meant "the net is stowed, so of course the service is
         * down" or "the net is open and the service failed to register" -- two completely different
         * situations reading identically.
         *
         * That is the same failure this whole report was built to fix, reproduced inside the fix: a
         * readout that cannot distinguish its own states. The most important fact goes first.
         */
        parts += when (_state.value.status) {
            FieldNetStatus.ON_NET -> "NET OPEN"
            FieldNetStatus.LISTEN_ONLY -> "NET LISTENING"
            FieldNetStatus.STOWED -> "NET STOWED"
            FieldNetStatus.NO_RADIO -> "NO RADIO"
            FieldNetStatus.RADIO_OFF -> "RADIO OFF"
            FieldNetStatus.NO_CLEARANCE -> "NO CLEARANCE"
        }
        parts += if (a.isEnabled) "RADIO ON" else "RADIO OFF"
        parts += if (hasClearance()) "CLEARED" else "NO CLEARANCE"
        parts += if (a.bluetoothLeAdvertiser != null) "CAN ADVERTISE" else "NO ADVERTISER"
        // Distinguished from a failure. A stowed net has no service BY DESIGN, and reporting
        // that as SERVICE DOWN invites exactly the alarm the Director reasonably felt.
        parts += when {
            serviceReady -> "SERVICE UP"
            _state.value.status == FieldNetStatus.STOWED -> "SERVICE IDLE (NET STOWED)"
            else -> "SERVICE DOWN"
        }
        parts += "${subscribers.size} LISTENING"
        parts += "${clients.size} LINKED"
        val mtu = mtus.values.maxOrNull()
        if (mtu != null) parts += "MTU $mtu"
        if (pending.isNotEmpty()) parts += "${pending.size} QUEUED"
        // The latch, on the readout. A queue with frames in it and nothing in flight is a stall the
        // Operator can see; the whole reason this report exists is that the last one could not
        // distinguish its own states.
        parts += if (inFlight) "FRAME IN FLIGHT" else "QUEUE CLEAR"
        return parts.joinToString(" \u00b7 ")
    }

    /**
     * Push a frame through the protocol WITHOUT a radio, as if a peer had sent it.
     *
     * Separates "the protocol path is broken" from "no peer is reaching us", which was the exact
     * ambiguity of the first hardware report. It exercises the real chunker, the real reassembler
     * and the real receive callback -- everything except the BLE stack -- so a loopback that lands
     * in the log proves the whole software path and points the finger squarely at the radio or the
     * peer.
     */
    fun loopbackSelfTest() {
        val tx = FieldTransmission(_state.value.callsign, "Loopback check. Protocol path is good.")
        msgId = (msgId + 1) % FieldLink.MSG_ID_WRAP
        // Chunked at the SMALLEST possible MTU so the multi-chunk reassembly path is what gets
        // tested, not the trivial single-frame one.
        FieldLink.chunkTransmission(tx, msgId, FieldLink.MIN_CHUNK_BYTES)
            .forEach { ingest(LOOPBACK_PEER, it.toByteArray(Charsets.UTF_8)) }
    }

    private fun mtuFor(address: String) = mtus[address] ?: DEFAULT_MTU

    private fun markLinked(address: String) = _state.update { s ->
        s.copy(peers = s.peers.map { if (it.address == address) it.copy(linked = true) else it })
    }

    private fun markUnlinked(address: String) = _state.update { s ->
        // Dropped entirely rather than shown greyed out: a peer that is gone is gone, and a stale
        // row that still reads like a contact is the kind of confidently-wrong readout the RADIO
        // reception meter was rebuilt to avoid.
        s.copy(peers = s.peers.filterNot { it.address == address })
    }

    private companion object {
        /** BLE's pre-negotiation default. */
        const val DEFAULT_MTU = 23

        /** Shown until the peer's callsign characteristic has been read. */
        const val PENDING_CALLSIGN = "…"

        /** Far enough above any real message chunk count to only catch a runaway. */
        const val MAX_QUEUED_OPS = 256

        /**
         * How long one GATT operation may stay outstanding before the queue gives up on it.
         *
         * Well above a healthy round trip -- a notify or a write acknowledges in single-digit
         * milliseconds on a live link -- and well below the Operator patience. It is not tuned to
         * BLE timings because it is not trying to catch a slow link; it is trying to catch a
         * callback that is NEVER COMING, and those do not get faster with waiting.
         */
        const val OP_TIMEOUT_MS = 5_000L

        /** Peer key for the loopback self-test, so it cannot collide with a real address. */
        const val LOOPBACK_PEER = "LOOPBACK"
    }
}
