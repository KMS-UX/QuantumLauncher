package com.quantumos.optics.capture

import android.content.Context
import android.net.Uri
import com.quantumos.optics.SpoolDatabase
import com.quantumos.optics.SpoolLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class CamNotice(val text: String, val warn: Boolean)

/** One press of the shutter: the file the camera wrote, and what was chosen and measured then. */
class Shot(
    val file: File,
    val takenAt: Long,
    val settings: CamSettings,
    val defocusError: Float,
    val pointing: Pointing?,
    val fix: Fix?,
)

/** What a shot is for. */
sealed interface Take {
    data object Single : Take
    data object First : Take
    data class Second(val first: Uri) : Take
}

/*
 * Everything that happens to a photo after the shutter. It belongs to the process and not to the
 * screen, so leaving CAM or turning the unit right after a shot loses nothing.
 *
 * The order is what keeps the Operator's photo safe:
 *   1. the camera writes into the app's own space, never straight into the gallery;
 *   2. that file goes to the gallery as the original, and is erased here only once the gallery's copy
 *      has been read back. If the gallery refuses it, it stays here and is offered again when CAM opens;
 *   3. the frame goes into the spool;
 *   4. the film version is made as a second photo. If that fails, the original is what's left.
 */
class Darkroom private constructor(private val app: Context) {

    val store = CamStore(app)
    val photos = PhotoStore(app)
    private val dao get() = SpoolDatabase.getDatabase(app).spoolLogDao()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** One film version at a time: each needs several full-size pictures in memory. */
    private val tank = Mutex()

    /** Files somebody is still working on, which [recover] must leave alone. */
    private val inWork: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val held = File(app.filesDir, "optics/held")

    private val _notice = MutableStateFlow<CamNotice?>(null)
    val notice: StateFlow<CamNotice?> = _notice.asStateFlow()

    private val _latest = MutableStateFlow<Uri?>(null)
    val latest: StateFlow<Uri?> = _latest.asStateFlow()

    private val _firstExposure = MutableStateFlow(store.firstExposure)
    /** The first half of a double exposure, waiting for the second. */
    val firstExposure: StateFlow<Uri?> = _firstExposure.asStateFlow()

    private val _nextFrame = MutableStateFlow(store.nextFrame(0))
    val nextFrame: StateFlow<Int> = _nextFrame.asStateFlow()

    fun say(text: String, warn: Boolean = false) { _notice.value = CamNotice(text, warn) }

    /** Takes a notice down, unless a newer one has replaced it. */
    fun unsay(old: CamNotice) { _notice.compareAndSet(old, null) }

    private fun setFirst(uri: Uri?) {
        store.firstExposure = uri
        _firstExposure.value = uri
    }

    /** Lets go of a waiting first exposure. The photo itself stays where it is. */
    fun releaseFirst() = setFirst(null)

    /** A new, empty place for the camera to write to, or null when the storage refuses even that. */
    fun newFrame(takenAt: Long, take: Take): File? {
        val role = when (take) {
            Take.Single -> ""
            Take.First -> "de1"
            is Take.Second -> "de2"
        }
        held.mkdirs()
        if (!held.isDirectory) return null
        return File(held, PhotoNames.original(takenAt, role) + ".jpg").also { inWork += it.name }
    }

    /** The camera never finished this one. */
    fun discard(file: File) {
        scope.launch {
            runCatching { file.delete() }
            inWork -= file.name
        }
    }

    /**
     * Takes over a file the camera has written. [onSecured] is called once, on the main thread: true
     * when there really is a photo, and the next press may come.
     */
    fun expose(shot: Shot, take: Take, onSecured: (Boolean) -> Unit) {
        scope.launch {
            var told = false
            suspend fun tell(secured: Boolean) {
                if (told) return
                told = true
                withContext(Dispatchers.Main) { onSecured(secured) }
            }
            try {
                if (photos.isPhoto(Uri.fromFile(shot.file))) {
                    if (take == Take.First) secureFirst(shot) { tell(true) }
                    else secureFrame(shot, take as? Take.Second) { tell(true) }
                } else {
                    shot.file.delete()
                    say("EXPOSURE FAILED // NO PICTURE WAS WRITTEN", warn = true)
                }
            } catch (e: Throwable) {
                // The photo itself is in the gallery or still held here. Only the work on it stopped.
                e.printStackTrace()
                say("PROCESSING STOPPED // ORIGINAL KEPT", warn = true)
            } finally {
                inWork -= shot.file.name
                tell(false)
            }
        }
    }

    /** The original into the gallery. Its address there, or its address here if the gallery refused. */
    private fun keepOriginal(file: File, takenAt: Long): Uri {
        val uri = photos.publish(file, file.nameWithoutExtension, takenAt)
        if (uri == null) {
            say("GALLERY REFUSED THE PHOTO // HELD IN CAM", warn = true)
            return Uri.fromFile(file)
        }
        file.delete()
        return uri
    }

    private suspend fun secureFirst(shot: Shot, secured: suspend () -> Unit) {
        val original = keepOriginal(shot.file, shot.takenAt)
        setFirst(original)
        _latest.value = original
        if (original.scheme != "file") say("FIRST EXPOSURE SECURED // COCK SHUTTER AGAIN")
        secured()
    }

    private suspend fun secureFrame(shot: Shot, second: Take.Second?, secured: suspend () -> Unit) {
        // Both halves are safe on their own from here, so the next press starts a new frame.
        if (second != null) setFirst(null)
        secured()

        val original = keepOriginal(shot.file, shot.takenAt)
        _latest.value = original
        val exposure = photos.exposure(original)
        val frame = store.takeFrame(dao.highestFrame() ?: 0)
        _nextFrame.value = frame + 1
        val fix = shot.fix.takeIf { shot.settings.stampPosition }
        val id = dao.insertLog(
            SpoolLog(
                uriString = original.toString(),
                timestamp = shot.takenAt,
                iso = exposure.iso,
                shutterSpeed = exposure.shutter,
                latitude = fix?.latitude,
                longitude = fix?.longitude,
                heading = shot.pointing?.heading,
                pitch = shot.pointing?.pitch,
                filmProfile = SpoolLabels.ORIGINAL,
                isDeveloping = shot.settings.developDelay,
                devStartTime = if (shot.settings.developDelay) System.currentTimeMillis() else 0L,
                aperture = exposure.aperture,
                exposureMeasured = exposure.isMeasured,
                positionAccuracy = fix?.accuracyM,
                originalUri = original.toString(),
                frameNumber = frame,
            )
        )
        if (shot.settings.developDelay) {
            scope.launch {
                delay(DEVELOP_MS)
                runCatching { dao.completeDevelopment(id) }
            }
        }

        val firstHeld = second?.first?.takeIf { it.scheme == "file" }?.lastPathSegment
        if (firstHeld != null) inWork += firstHeld
        try {
            tank.withLock { develop(shot, second, original, exposure, fix, frame, id) }
        } finally {
            if (firstHeld != null) inWork -= firstHeld
        }
    }

    private suspend fun develop(
        shot: Shot, second: Take.Second?, original: Uri, exposure: ExposureReading, fix: Fix?, frame: Int, id: Long,
    ) {
        val settings = shot.settings
        val defocused = shot.defocusError > 0.12f
        val failure = if (second != null) "MERGE FAILED // BOTH ORIGINALS KEPT" else "FILM VERSION FAILED // ORIGINAL KEPT"

        val film: Uri? = try {
            val upright = photos.decodeUpright(original)
            val picture = if (second == null || upright == null) upright else {
                val first = photos.decodeUpright(second.first)
                val merged = first?.let { mergeExposures(it, upright) }
                first?.recycle()
                upright.recycle()
                merged
            }
            if (picture == null) null else {
                val imprint = if (!settings.burn) emptyList() else Imprint.lines(
                    shot.takenAt, exposure, settings, fix, shot.pointing, frame, defocused
                )
                val rendered = renderFilm(
                    picture, settings.film, settings.filmIso, shot.takenAt, settings.goodOldTimes,
                    shot.defocusError, imprint
                )
                picture.recycle()
                val file = photos.write(rendered, madeFrom = original)
                rendered.recycle()
                file?.let { publishAndErase(it, PhotoNames.film(shot.takenAt, settings.film, second != null, defocused), shot.takenAt) }
            }
        } catch (e: Throwable) {
            // Out of memory included: the original doesn't depend on any of this.
            e.printStackTrace()
            null
        }
        if (film == null) {
            say(failure, warn = true)
            return
        }
        _latest.value = film
        dao.setFilmVersion(id, film.toString(), SpoolLabels.film(settings.film, second != null, defocused))
        if (second != null) say("EMULSION MERGED // SECURED")
    }

    private fun publishAndErase(file: File, name: String, takenAt: Long): Uri? =
        try { photos.publish(file, name, takenAt) } finally { file.delete() }

    /** FIX EMULSION: always a new photo and a new frame in the spool. [onDone] is on the main thread. */
    fun fixEmulsion(log: SpoolLog, contrast: Float, exposureOffset: Float, grain: Float, onDone: (Boolean) -> Unit) {
        scope.launch {
            var fixed = false
            try {
                val source = Uri.parse(log.uriString)
                val picture = tank.withLock {
                    photos.decodeUpright(source)?.let { before ->
                        val after = renderFixed(before, contrast, exposureOffset, grain)
                        before.recycle()
                        val file = photos.write(after, madeFrom = source)
                        after.recycle()
                        file?.let { publishAndErase(it, PhotoNames.fixed(log.timestamp), log.timestamp) }
                    }
                }
                if (picture == null) {
                    if (photos.isPhoto(source)) say("FIX FAILED // PHOTO UNCHANGED", warn = true)
                    else say("PHOTO NOT FOUND // NOTHING TO FIX", warn = true)
                } else {
                    _latest.value = picture
                    fixed = true
                    say("EMULSION FIXED // SAVED AS A NEW PHOTO")
                    dao.insertLog(
                        log.copy(
                            id = 0,
                            uriString = picture.toString(),
                            filmProfile = SpoolLabels.fixed(log.filmProfile),
                            isDeveloping = false,
                            devStartTime = 0L,
                        )
                    )
                }
            } catch (e: Throwable) {
                e.printStackTrace()
                say(if (fixed) "SAVED TO GALLERY // SPOOL REFUSED IT" else "FIX FAILED // PHOTO UNCHANGED", warn = true)
            } finally {
                withContext(Dispatchers.Main) { onDone(fixed) }
            }
        }
    }

    fun clearSpool() {
        scope.launch {
            runCatching { dao.deleteAllLogs() }
                .onSuccess { say("SPOOL LOG ERASED // PHOTOS KEPT") }
                .onFailure { say("SPOOL LOG NOT ERASED", warn = true) }
        }
    }

    /** When CAM opens: photos the gallery refused, or that a stopped app left behind, get another try. */
    fun recover() {
        scope.launch {
            runCatching { _nextFrame.value = store.nextFrame(dao.highestFrame() ?: 0) }
            var moved = 0
            var left = 0
            // CameraX writes under a name of its own first and renames when it's done, so only finished
            // photos have ours. What it left behind when the app was stopped is kept if there's a picture in it.
            val yesterday = System.currentTimeMillis() - 24 * 3_600_000L
            held.listFiles { f -> !f.name.startsWith(PhotoNames.PREFIX) && f.lastModified() < yesterday }
                .orEmpty().forEach { file ->
                    if (photos.isPhoto(Uri.fromFile(file))) {
                        file.renameTo(File(held, PhotoNames.original(file.lastModified(), "found") + ".jpg"))
                    } else file.delete()
                }
            for (file in held.listFiles { f -> f.name.startsWith(PhotoNames.PREFIX) && f.name.endsWith(".jpg") }.orEmpty()) {
                if (!inWork.add(file.name)) continue
                try {
                    val old = Uri.fromFile(file)
                    if (!file.exists() || !photos.isPhoto(old)) continue
                    val uri = photos.publish(file, file.nameWithoutExtension, file.lastModified())
                    if (uri == null) { left++; continue }
                    dao.movePhoto(old.toString(), uri.toString())
                    if (_firstExposure.value == old) setFirst(uri)
                    file.delete()
                    moved++
                } catch (e: Exception) {
                    e.printStackTrace()
                } finally {
                    inWork -= file.name
                }
            }
            if (left > 0) say("GALLERY REFUSES PHOTOS // $left HELD IN CAM", warn = true)
            else if (moved > 0) say("HELD PHOTOS MOVED TO GALLERY: $moved")

            val first = _firstExposure.value
            if (first != null && !photos.isPhoto(first)) {
                setFirst(null)
                say("FIRST EXPOSURE IS GONE // START AGAIN", warn = true)
            }
        }
    }

    companion object {
        const val DEVELOP_MS = 8_000L

        @Volatile
        private var instance: Darkroom? = null

        fun get(context: Context): Darkroom = instance ?: synchronized(this) {
            instance ?: Darkroom(context.applicationContext).also { instance = it }
        }
    }
}
