package com.spindle.vinyl.media

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.KeyEvent
import androidx.annotation.MainThread
import com.spindle.vinyl.core.Capabilities
import com.spindle.vinyl.core.CustomActionUi
import com.spindle.vinyl.core.ListenerAccess
import com.spindle.vinyl.core.NowPlaying
import com.spindle.vinyl.core.PlayQueue
import com.spindle.vinyl.core.PlaybackSnapshot
import com.spindle.vinyl.core.PlayerHub
import com.spindle.vinyl.core.PlayerState
import com.spindle.vinyl.core.QueueEntry
import com.spindle.vinyl.core.SessionInfo
import com.spindle.vinyl.core.SourceApp
import com.spindle.vinyl.core.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 *  The process-wide model of the system's media sessions. [VinylListenerService] attaches to it
 *  while it is connected; [MediaLayer] feeds it settings; [MediaCommands] drives it. It decides
 *  which session is shown, resolves that session's art and publishes [PlayerState] to [PlayerHub].
 *
 *  Everything here runs on the main thread, which is where the listener and controller callbacks
 *  arrive; only [shownController] and [attached] are read from other threads.
 */
@MainThread
internal object SessionTracker {

    /** How long a new track may wait for its art before it is published without it. */
    private const val ART_GRACE_MS = 250L
    /** How long an optimistic play/pause/seek is shown without the player confirming it. */
    private const val OPTIMISTIC_TIMEOUT_MS = 1_500L
    private const val NO_ART_KEY = "none"
    /** Waits before each retry of a failed [attach]. */
    private val ATTACH_RETRY_MS = longArrayOf(1_000, 3_000, 10_000, 10_000, 10_000)

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var appContext: Context
    private lateinit var labels: AppLabels
    private lateinit var artResolver: ArtResolver

    private var service: NotificationListenerService? = null
    private var sessionManager: MediaSessionManager? = null
    private val entries = LinkedHashMap<MediaSession.Token, Entry>()
    private val notificationArt = NotificationArtStore()
    private var nextId = 0

    private var ignored: Set<String> = emptySet()
    private var settingsLoaded = false
    private var userSelectedId: String? = null
    private var userSelectedAt = 0L
    private var shown: Entry? = null

    private var holdingForArt = false
    private var publishPosted = false
    private var lastPublished: PlayerState? = null

    /** Controller of the shown session, for commands that must answer synchronously from any thread. */
    @Volatile
    var shownController: MediaController? = null
        private set

    @Volatile
    var attached = false
        private set

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { onSessionsChanged(it) }
    private val retryAttach = Runnable(::tryAttach)
    private var attachTries = 0
    private val publishRunnable = Runnable {
        publishPosted = false
        publishNow()
    }
    private val artGraceOver = Runnable {
        holdingForArt = false
        schedulePublish()
    }

    private class Optimistic(val snapshot: PlaybackSnapshot, val confirmedBy: (PlaybackSnapshot) -> Boolean)

    private class Entry(
        val id: String,
        val token: MediaSession.Token,
        val controller: MediaController,
        val source: SourceApp,
    ) {
        val pkg get() = source.packageName
        var order = 0
        var alive = true
        var metadata: MediaMetadata? = null
        var state: PlaybackState? = null
        lateinit var track: Track
        var realTitle: String? = null
        var snapshot = PlaybackSnapshot(isPlaying = false, positionMs = -1, updateTimeElapsed = 0, speed = 1f)
        var capabilities = Capabilities()
        var customActions = emptyList<CustomActionUi>()
        /** The player's queue, mapped; only the shown session keeps one (queues can be big) */
        var queueItems = emptyList<QueueEntry>()
        var queueTitle: CharSequence? = null
        var queue: PlayQueue? = null
        /** elapsedRealtime of the last start of playback, 0 if never seen playing */
        var playingSince = 0L
        var optimistic: Optimistic? = null
        lateinit var revertOptimistic: Runnable
        lateinit var callback: MediaController.Callback

        /** Art of the current [track]; cleared when the track changes */
        var art: ArtResolver.Art? = null
        var artSource: ArtResolver.Source? = null
        var artJob: Job? = null
        var artGeneration = 0
        /** Track + URIs of the running art job when it has no bitmaps, see [resolveArt] */
        var artUriSignature: String? = null
        /** A media notification arrived while art was resolving: try the icon again afterwards */
        var recheckIcon = false

        val effective get() = optimistic?.snapshot ?: snapshot
    }

    fun init(context: Context) {
        if (::appContext.isInitialized) return
        appContext = context.applicationContext
        labels = AppLabels(appContext.packageManager)
        artResolver = ArtResolver(appContext)
    }

    /** Lets go of cached album art (see [ArtResolver.trimMemory]); the art showing stays. */
    fun trimMemory() {
        if (::artResolver.isInitialized) artResolver.trimMemory()
    }

    // ---- Listener lifecycle -------------------------------------------------------------------

    /**
     *  Starts following the system's sessions through [svc]. If the session calls fail (typically a
     *  SecurityException while access and binding are still settling) [svc] stays pending and the
     *  attach is retried a few times with backoff, until it works or the service detaches.
     */
    fun attach(svc: NotificationListenerService) {
        if (service === svc && attached) return
        service?.let(::detach)
        init(svc)
        service = svc
        attachTries = 0
        tryAttach()
    }

    private fun tryAttach() {
        val svc = service ?: return
        if (attached) return
        val component = ListenerAccess.component(svc)
        try {
            val msm = svc.getSystemService(MediaSessionManager::class.java)
                ?: throw IllegalStateException("No MediaSessionManager")
            msm.addOnActiveSessionsChangedListener(sessionsListener, component, main)
            sessionManager = msm
            attached = true
            prefetchNotificationArt(svc)
            onSessionsChanged(msm.getActiveSessions(component))
        } catch (_: Exception) {
            releaseSessions()
            ATTACH_RETRY_MS.getOrNull(attachTries++)?.let { main.postDelayed(retryAttach, it) }
        }
        schedulePublish()
    }

    /** Art fallbacks for players without art in their metadata; the sessions work without them. */
    private fun prefetchNotificationArt(svc: NotificationListenerService) {
        try {
            svc.activeNotifications?.forEach { if (it.packageName != appContext.packageName) notificationArt.put(it) }
        } catch (_: Exception) {
        }
    }

    /**
     *  Self-heal, main thread: re-reads the session list and every session's metadata and state,
     *  in case the system dropped a callback (a player restarted, a ROM froze us for a while), and
     *  retries a failed attach. Cheap when nothing changed. Returns whether we are attached.
     */
    fun refresh(): Boolean {
        val svc = service ?: return false
        if (!attached) {
            main.removeCallbacks(retryAttach)
            attachTries = 0
            tryAttach()
            return attached
        }
        val msm = sessionManager ?: return true
        try {
            onSessionsChanged(msm.getActiveSessions(ListenerAccess.component(svc)))
            for (e in entries.values.toList()) {
                if (!e.alive) continue
                val m = e.controller.metadata
                if (MediaMapping.track(e.pkg, e.source.label, m) != e.track) onMetadata(e, m)
                val st = e.controller.playbackState
                if (st != null && (e.state == null || st.state != e.state!!.state || st.lastPositionUpdateTime != e.state!!.lastPositionUpdateTime)) onState(e, st)
            }
        } catch (_: Exception) {
            //The binding went stale under us: start over
            releaseSessions()
            attachTries = 0
            tryAttach()
        }
        return attached
    }

    /** Idempotent; only the service instance that attached can detach. */
    fun detach(svc: NotificationListenerService) {
        if (service !== svc) return
        main.removeCallbacks(retryAttach)
        releaseSessions()
        service = null
    }

    /** Drops the session listener and everything learned through it; the service stays as it is. */
    private fun releaseSessions() {
        try {
            sessionManager?.removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (_: Exception) {
        }
        entries.values.forEach(::release)
        entries.clear()
        notificationArt.clear()
        sessionManager = null
        attached = false
        shown = null
        shownController = null
        userSelectedId = null
        endArtGrace()
    }

    fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!attached || sbn.packageName == appContext.packageName) return
        if (!notificationArt.put(sbn)) return
        // A fresh icon only matters to the shown session when its metadata gave no art
        val e = shown ?: return
        if (sbn.packageName != e.pkg || e.artSource == ArtResolver.Source.METADATA) return
        if (e.artJob?.isActive == true) e.recheckIcon = true else resolveArt(e)
    }

    fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (attached) notificationArt.remove(sbn)
    }

    // ---- Sessions -----------------------------------------------------------------------------

    private fun onSessionsChanged(controllers: List<MediaController>?) {
        if (!attached) return
        val now = SystemClock.elapsedRealtime()
        val seen = HashSet<MediaSession.Token>()
        controllers.orEmpty().forEachIndexed { index, c ->
            if (c.packageName == appContext.packageName) return@forEachIndexed
            val token = c.sessionToken
            seen += token
            val e = entries[token] ?: track(c, token, now - index) ?: return@forEachIndexed
            e.order = index
        }
        val it = entries.values.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (e.token !in seen) {
                release(e)
                it.remove()
            }
        }
        evaluate()
    }

    /**
     *  Starts following a controller. Sessions already playing when we first see them get a
     *  playingSince that follows the system's ordering (most recently active first).
     */
    private fun track(c: MediaController, token: MediaSession.Token, initialPlayingSince: Long): Entry? {
        val e = Entry("${c.packageName}#${nextId++}", token, c, SourceApp(c.packageName, labels.label(c.packageName)))
        e.revertOptimistic = Runnable {
            e.optimistic = null
            schedulePublish()
        }
        e.callback = object : MediaController.Callback() {
            override fun onMetadataChanged(metadata: MediaMetadata?) {
                if (e.alive) onMetadata(e, metadata)
            }

            override fun onPlaybackStateChanged(state: PlaybackState?) {
                if (e.alive) onState(e, state)
            }

            override fun onQueueChanged(queue: MutableList<MediaSession.QueueItem>?) {
                if (e.alive) onQueue(e, queue, e.queueTitle)
            }

            override fun onQueueTitleChanged(title: CharSequence?) {
                if (e.alive) onQueue(e, null, title, itemsChanged = false)
            }

            override fun onSessionDestroyed() {
                if (!e.alive) return
                entries.remove(e.token)
                release(e)
                evaluate()
            }
        }
        try {
            e.metadata = c.metadata
            e.state = c.playbackState
            c.registerCallback(e.callback, main)
        } catch (_: Exception) {
            return null // the session died while we looked at it
        }
        updateTrack(e)
        updateState(e, SystemClock.elapsedRealtime())
        if (e.snapshot.isPlaying) e.playingSince = initialPlayingSince
        entries[token] = e
        return e
    }

    private fun release(e: Entry) {
        e.alive = false
        e.artJob?.cancel()
        main.removeCallbacks(e.revertOptimistic)
        try {
            e.controller.unregisterCallback(e.callback)
        } catch (_: Exception) {
        }
    }

    private fun onMetadata(e: Entry, metadata: MediaMetadata?) {
        e.metadata = metadata
        val oldKey = e.track.key
        updateTrack(e)
        if (e.track.key != oldKey) {
            // Never show the previous song's art on the new one
            e.art = null
            e.artSource = null
            e.artJob?.cancel()
            e.artGeneration++
            if (e === shown) {
                startArtGrace()
                readQueue(e)
            }
        }
        if (e === shown) resolveArt(e)
        evaluate()
    }

    private fun onState(e: Entry, state: PlaybackState?) {
        e.state = state
        updateState(e, SystemClock.elapsedRealtime())
        e.optimistic?.let {
            if (it.confirmedBy(e.snapshot)) {
                e.optimistic = null
                main.removeCallbacks(e.revertOptimistic)
            }
        }
        evaluate()
    }

    private fun onQueue(e: Entry, items: List<MediaSession.QueueItem>?, title: CharSequence?, itemsChanged: Boolean = true) {
        e.queueTitle = title
        //Sessions in the background keep none; they read theirs when shown (see [readQueue])
        if (e !== shown) {
            dropQueue(e)
            return
        }
        if (itemsChanged) e.queueItems = MediaMapping.queueItems(items, e.state?.activeQueueItemId ?: PlayQueue.UNKNOWN_ID)
        e.queue = MediaMapping.queue(e.queueItems, e.queueTitle, e.state)
        schedulePublish()
    }

    /** Reads the queue straight from the player: when a session becomes the shown one, and on each new song (a dropped callback can't leave it stale for long). */
    private fun readQueue(e: Entry) {
        try {
            e.queueTitle = e.controller.queueTitle
            e.queueItems = MediaMapping.queueItems(e.controller.queue, e.state?.activeQueueItemId ?: PlayQueue.UNKNOWN_ID)
        } catch (_: Exception) {
            e.queueItems = emptyList()
        }
        e.queue = MediaMapping.queue(e.queueItems, e.queueTitle, e.state)
    }

    private fun dropQueue(e: Entry) {
        e.queueItems = emptyList()
        e.queue = null
    }

    private fun updateTrack(e: Entry) {
        e.track = MediaMapping.track(e.pkg, e.source.label, e.metadata)
        e.realTitle = MediaMapping.realTitle(e.metadata)
    }

    private fun updateState(e: Entry, now: Long) {
        val wasPlaying = e.snapshot.isPlaying
        e.snapshot = MediaMapping.snapshot(e.state, now)
        e.capabilities = MediaMapping.capabilities(e.state)
        e.customActions = MediaMapping.customActions(e.state, e.pkg)
        e.queue = MediaMapping.queue(e.queueItems, e.queueTitle, e.state)
        if (e.snapshot.isPlaying && !wasPlaying) e.playingSince = now
    }

    // ---- Selection ----------------------------------------------------------------------------

    fun setIgnored(packages: Set<String>) {
        val added = packages - ignored
        ignored = packages
        settingsLoaded = true
        userSelectedId?.let { id -> if (entries.values.any { it.id == id && it.pkg in added }) userSelectedId = null }
        evaluate()
    }

    private fun isIgnored(e: Entry) = e.pkg in ignored

    /** The session to show, by the rules of [SessionChoice.choose]. */
    private fun choose(): Entry? {
        val choice = SessionChoice.choose(
            entries.values.map {
                SessionChoice.Candidate(it, it.id, isIgnored(it), it.snapshot.isPlaying, it.playingSince, it.metadata != null, it.order)
            },
            userSelectedId,
            userSelectedAt,
            shown?.takeIf { it.alive },
        )
        if (!choice.keepPick) userSelectedId = null
        return choice.shown
    }

    private fun evaluate() {
        if (attached && settingsLoaded) {
            val next = choose()
            if (next !== shown) {
                shown?.let(::dropQueue)
                next?.let(::readQueue)
                shown = next
                shownController = next?.controller
                if (next != null) {
                    if (next.art == null) startArtGrace() else endArtGrace()
                    resolveArt(next)
                } else {
                    endArtGrace()
                }
            }
        }
        schedulePublish()
    }

    // ---- Art ----------------------------------------------------------------------------------

    /**
     *  (Re)starts art resolution for [e]'s current metadata, superseding any running job, except
     *  when a running job is already fetching the same URIs for the same song: some players re-send
     *  metadata every second, which would otherwise restart a slow download forever.
     */
    private fun resolveArt(e: Entry) {
        val m = e.metadata
        val trackKey = e.track.key
        val bitmaps = listOfNotNull(
            m?.getBitmap(MediaMetadata.METADATA_KEY_ART),
            m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART),
            m?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON),
        )
        val uris = listOf(
            MediaMetadata.METADATA_KEY_ART_URI,
            MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
            MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI,
        ).mapNotNull { key -> m?.getString(key)?.trim()?.takeIf { it.isNotEmpty() }?.let(Uri::parse) }
        val uriSignature = if (bitmaps.isEmpty()) "$trackKey|$uris" else null
        if (e.artJob?.isActive == true && uriSignature != null && uriSignature == e.artUriSignature) return
        e.artUriSignature = uriSignature
        val generation = ++e.artGeneration
        e.artJob?.cancel()
        e.recheckIcon = false
        val request = ArtResolver.Request(
            trackKey = trackKey,
            bitmaps = bitmaps,
            uris = uris,
            icon = {
                withContext(Dispatchers.Main.immediate) {
                    if (e.alive) notificationArt.find(e.token, e.pkg, e.realTitle) else null
                }
            },
        )
        e.artJob = scope.launch {
            val result = artResolver.resolve(request)
            if (!e.alive || generation != e.artGeneration || e.track.key != trackKey) return@launch
            // No art for the same song keeps what is shown: players often re-send metadata without it
            if (result != null) {
                e.artSource = result.source
                if (e.art?.key != result.art.key) e.art = result.art
                if (e === shown) endArtGrace()
            }
            if (e.recheckIcon && e.artSource != ArtResolver.Source.METADATA) {
                e.artUriSignature = null // this job is still active; don't let it count as a duplicate
                resolveArt(e)
            }
        }
    }

    /**
     *  Holds publishing back briefly after a track (or session) change so the new title and its art
     *  usually land together. The hold is never extended, so rapid skipping still publishes at
     *  least every [ART_GRACE_MS]. A "no art" result doesn't end it early: players commonly send
     *  the title first and the art a moment later.
     */
    private fun startArtGrace() {
        if (holdingForArt) return
        holdingForArt = true
        main.postDelayed(artGraceOver, ART_GRACE_MS)
    }

    private fun endArtGrace() {
        if (holdingForArt) {
            holdingForArt = false
            main.removeCallbacks(artGraceOver)
        }
        schedulePublish()
    }

    // ---- Commands (main thread; false = no session to control, caller falls back) ------------

    private inline fun withShown(block: (Entry) -> Unit): Boolean {
        val e = shown?.takeIf { attached && it.alive } ?: return false
        try {
            block(e)
        } catch (_: Exception) {
            // DeadObject / IllegalState from a session that is going away
        }
        return true
    }

    fun play() = withShown {
        it.controller.transportControls.play()
        setOptimisticPlaying(it, true)
    }

    fun pause() = withShown {
        it.controller.transportControls.pause()
        setOptimisticPlaying(it, false)
    }

    /** Players that never report a state get a real toggle key, since we can't know which way to go. */
    fun playPause() = withShown {
        when {
            it.state == null -> {
                it.controller.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
                it.controller.dispatchMediaButtonEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
            }
            it.effective.isPlaying -> {
                it.controller.transportControls.pause()
                setOptimisticPlaying(it, false)
            }
            else -> {
                it.controller.transportControls.play()
                setOptimisticPlaying(it, true)
            }
        }
    }

    fun next() = withShown { it.controller.transportControls.skipToNext() }

    fun previous() = withShown { it.controller.transportControls.skipToPrevious() }

    fun seekTo(positionMs: Long) = withShown {
        it.controller.transportControls.seekTo(positionMs)
        if (it.state != null) {
            val cur = it.effective
            val snap = cur.copy(positionMs = positionMs.coerceAtLeast(0), updateTimeElapsed = SystemClock.elapsedRealtime())
            // Keep waiting for a pending play/pause confirmation; otherwise any fresh state settles it
            setOptimistic(it, snap, it.optimistic?.confirmedBy ?: { true })
        }
    }

    fun customAction(actionId: String) = withShown { e ->
        val action = e.state?.customActions?.firstOrNull { it.action == actionId } ?: return@withShown
        e.controller.transportControls.sendCustomAction(action, action.extras)
    }

    fun skipToQueueItem(id: Long) = withShown { it.controller.transportControls.skipToQueueItem(id) }

    fun selectSession(sessionId: String) {
        if (entries.values.none { it.id == sessionId }) return
        userSelectedId = sessionId
        userSelectedAt = SystemClock.elapsedRealtime()
        evaluate()
    }

    /**
     *  Shows the expected result of play/pause right away, with the position re-based to now so
     *  the progress doesn't jump. Cleared when the player confirms, or after a timeout (which
     *  reverts to the player's real state). Skipped when the player never reported a state.
     */
    private fun setOptimisticPlaying(e: Entry, playing: Boolean) {
        val cur = e.effective
        if (e.state == null || cur.isPlaying == playing) return
        val now = SystemClock.elapsedRealtime()
        val snap = PlaybackSnapshot(
            isPlaying = playing,
            positionMs = MediaMapping.positionAt(cur, e.track.durationMs, now),
            updateTimeElapsed = now,
            speed = if (cur.speed == 0f) 1f else cur.speed,
        )
        setOptimistic(e, snap) { it.isPlaying == playing }
    }

    private fun setOptimistic(e: Entry, snapshot: PlaybackSnapshot, confirmedBy: (PlaybackSnapshot) -> Boolean) {
        e.optimistic = Optimistic(snapshot, confirmedBy)
        main.removeCallbacks(e.revertOptimistic)
        main.postDelayed(e.revertOptimistic, OPTIMISTIC_TIMEOUT_MS)
        schedulePublish()
    }

    // ---- Publishing ---------------------------------------------------------------------------

    /** Coalesces bursts (metadata + state usually arrive together) into one publish. */
    private fun schedulePublish() {
        if (publishPosted || holdingForArt) return
        publishPosted = true
        main.post(publishRunnable)
    }

    private fun publishNow() {
        if (holdingForArt || (attached && !settingsLoaded)) return
        val state = PlayerState(
            listenerConnected = attached,
            nowPlaying = shown?.let(::nowPlayingOf),
            sessions = entries.values.sortedBy { it.order }.map(::infoOf),
        )
        if (state != lastPublished) {
            lastPublished = state
            PlayerHub.publish(state)
        }
    }

    private fun nowPlayingOf(e: Entry) = NowPlaying(
        sessionId = e.id,
        source = e.source,
        track = e.track,
        art = e.art?.bitmap,
        artKey = e.art?.key ?: NO_ART_KEY,
        palette = e.art?.palette,
        playback = e.effective,
        capabilities = e.capabilities,
        customActions = e.customActions,
        queue = e.queue,
    )

    private fun infoOf(e: Entry) = SessionInfo(
        sessionId = e.id,
        source = e.source,
        title = e.track.title,
        artist = e.track.artist,
        isPlaying = e.effective.isPlaying,
        ignored = isIgnored(e),
        selected = e === shown,
    )
}
