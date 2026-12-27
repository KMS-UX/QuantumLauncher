package com.quantumos.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * BEACON: what the Operator wants from the lamp, and what the lamp really does.
 *
 * The two are kept apart because they differ exactly when it matters. The camera takes the torch
 * without asking, another app can put it out, and a call that raises no error still proves no light.
 * So BEACON reads ACTIVE only after Android has reported the torch lit.
 */
enum class BeaconStatus(val readout: String, val short: String) {
    DARK("DARK", "BEACON"),
    LIGHTING("PLEASE STANDBY", "STANDBY"),
    ON("ACTIVE", "BEACON ON"),
    TAKEN("TORCH TAKEN BY CAMERA", "TORCH TAKEN"),
    NO_FLASH("NO FLASH", "NO FLASH"),
    FAULT("FAULT", "BEACON FAULT");

    /** The Operator asked for light and there is none. */
    val isTrouble: Boolean get() = this == TAKEN || this == NO_FLASH || this == FAULT
}

/** What Android last reported about the flash unit. */
enum class TorchReading { UNKNOWN, OFF, ON, TAKEN }

enum class BeaconCommand { NONE, LIGHT, DOUSE }

/** What a running timer waits for. */
enum class BeaconWait(val ms: Long) {
    NONE(0),
    LIGHT(2500),     // asked for light, not confirmed yet
    DOUSE(2500),     // asked for dark, not confirmed yet
    WENT_OUT(1500),  // it went out by itself: a camera, or a hand on Android's own torch tile?
    RETRY(2000),     // Android said "in use" without naming a camera that will report back
}

data class BeaconStep(val desk: BeaconDesk, val command: BeaconCommand = BeaconCommand.NONE)

/** The rules, with no clock and no hardware: every event gives the next state and one order at most. */
data class BeaconDesk(
    val wanted: Boolean = false,
    val torch: TorchReading = TorchReading.UNKNOWN,
    val camerasBusy: Boolean = false,
    val wait: BeaconWait = BeaconWait.NONE,
    val noFlash: Boolean = false,
    val fault: String = "",
    val tries: Int = 0,
) {
    val status: BeaconStatus
        get() = when {
            torch == TorchReading.ON -> BeaconStatus.ON
            noFlash -> BeaconStatus.NO_FLASH
            wanted && (wait == BeaconWait.LIGHT || wait == BeaconWait.WENT_OUT) -> BeaconStatus.LIGHTING
            wanted -> BeaconStatus.TAKEN
            fault.isNotEmpty() -> BeaconStatus.FAULT
            else -> BeaconStatus.DARK
        }

    /** The last request has its answer, good or bad. */
    val isSettled: Boolean get() = wait != BeaconWait.LIGHT && wait != BeaconWait.DOUSE

    /** The next press means "off": the lamp is lit, or waits for the camera to let go. */
    val isUp: Boolean get() = wanted || torch == TorchReading.ON

    fun ask(on: Boolean): BeaconStep {
        val fresh = copy(wanted = on, wait = BeaconWait.NONE, noFlash = false, fault = "", tries = 0)
        return when {
            on && torch == TorchReading.ON -> BeaconStep(fresh)
            on && torch == TorchReading.TAKEN -> BeaconStep(fresh)
            on -> fresh.light()
            torch == TorchReading.ON || wait == BeaconWait.LIGHT ->
                BeaconStep(fresh.copy(wait = BeaconWait.DOUSE), BeaconCommand.DOUSE)
            else -> BeaconStep(fresh)
        }
    }

    fun torchReported(now: TorchReading): BeaconStep {
        val next = copy(torch = now)
        return when (now) {
            TorchReading.UNKNOWN -> BeaconStep(next)
            TorchReading.ON -> BeaconStep(
                next.copy(
                    wait = if (wait == BeaconWait.DOUSE) wait else BeaconWait.NONE,
                    noFlash = false, fault = "", tries = 0,
                )
            )
            TorchReading.TAKEN -> BeaconStep(next.copy(wait = BeaconWait.NONE, tries = 0))
            TorchReading.OFF -> when {
                !wanted -> BeaconStep(
                    next.copy(wait = BeaconWait.NONE, fault = if (torch == TorchReading.ON) "" else fault)
                )
                torch == TorchReading.ON && !camerasBusy -> BeaconStep(next.copy(wait = BeaconWait.WENT_OUT))
                torch == TorchReading.TAKEN -> next.light()      // the camera let go
                else -> BeaconStep(next)
            }
        }
    }

    /** Some lenses put the torch out without Android calling it "unavailable"; this tells us. */
    fun cameraReported(busy: Boolean): BeaconStep {
        val next = copy(camerasBusy = busy)
        return when {
            !wanted || torch != TorchReading.OFF -> BeaconStep(next)
            busy && wait == BeaconWait.WENT_OUT -> BeaconStep(next.copy(wait = BeaconWait.NONE))
            !busy && (wait == BeaconWait.NONE || wait == BeaconWait.RETRY) -> next.light()
            else -> BeaconStep(next)
        }
    }

    fun refused(inUse: Boolean, detail: String): BeaconStep = when {
        !wanted -> BeaconStep(
            copy(wait = BeaconWait.NONE, fault = if (torch == TorchReading.ON) detail else fault)
        )
        !inUse || tries >= MAX_TRIES -> BeaconStep(copy(wanted = false, wait = BeaconWait.NONE, fault = detail))
        torch == TorchReading.TAKEN || camerasBusy -> BeaconStep(copy(wait = BeaconWait.NONE))
        else -> BeaconStep(copy(wait = BeaconWait.RETRY, tries = tries + 1))
    }

    fun noFlashFound(): BeaconStep = BeaconStep(copy(wanted = false, wait = BeaconWait.NONE, noFlash = true))

    fun timeUp(): BeaconStep = when (wait) {
        BeaconWait.NONE -> BeaconStep(this)
        BeaconWait.LIGHT ->
            if (camerasBusy) BeaconStep(copy(wait = BeaconWait.NONE))
            // Ordered off again as well: a lamp nobody can vouch for must not stay lit unseen.
            else BeaconStep(copy(wanted = false, wait = BeaconWait.NONE, fault = "NO ANSWER FROM TORCH"), BeaconCommand.DOUSE)
        BeaconWait.DOUSE -> BeaconStep(
            copy(wait = BeaconWait.NONE, fault = if (torch == TorchReading.ON) "TORCH STAYS LIT" else "")
        )
        // No camera wanted it, so somebody switched it off on purpose. Don't light it against them.
        BeaconWait.WENT_OUT -> BeaconStep(copy(wanted = false, wait = BeaconWait.NONE))
        BeaconWait.RETRY -> light()
    }

    private fun light() = BeaconStep(copy(wait = BeaconWait.LIGHT), BeaconCommand.LIGHT)

    private companion object {
        const val MAX_TRIES = 5
    }
}

/** The hardware side. Orders return at once; the answers come back through [BeaconControl]. */
interface TorchDriver {
    fun light()
    fun douse()
}

/**
 * The one owner of BEACON, alive as long as the engine is. Call it on one thread, the engine's own.
 */
class BeaconControl(
    private val scope: CoroutineScope,
    private val onChange: (before: BeaconDesk, now: BeaconDesk) -> Unit,
) {
    var desk = BeaconDesk()
        private set

    private var driver: TorchDriver? = null
    private var timer: Job? = null
    private var waiting: List<() -> Unit> = emptyList()

    fun attach(torch: TorchDriver) { driver = torch }

    /** [onSettled] runs when the lamp has answered, which is the first moment anything may be said. */
    fun ask(on: Boolean, onSettled: () -> Unit = {}) {
        waiting = waiting + onSettled
        take(desk.ask(on))
    }

    fun torchReported(now: TorchReading) = take(desk.torchReported(now))
    fun cameraReported(busy: Boolean) = take(desk.cameraReported(busy))
    fun refused(inUse: Boolean, detail: String) = take(desk.refused(inUse, detail))
    fun noFlashFound() = take(desk.noFlashFound())

    private fun take(step: BeaconStep) {
        val before = desk
        desk = step.desk
        if (desk.wait != before.wait || step.command != BeaconCommand.NONE) {
            timer?.cancel()
            timer = if (desk.wait == BeaconWait.NONE) null else scope.launch {
                delay(desk.wait.ms)
                take(desk.timeUp())
            }
        }
        if (desk != before) onChange(before, desk)
        when (step.command) {
            BeaconCommand.NONE -> Unit
            BeaconCommand.LIGHT -> driver?.light() ?: refused(false, "NO TORCH DRIVER")
            BeaconCommand.DOUSE -> driver?.douse()
        }
        if (desk.isSettled && waiting.isNotEmpty()) {
            val ready = waiting
            waiting = emptyList()
            ready.forEach { it() }
        }
    }
}
