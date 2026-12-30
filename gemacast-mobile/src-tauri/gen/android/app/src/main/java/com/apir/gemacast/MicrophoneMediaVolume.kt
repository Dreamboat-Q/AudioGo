package com.apir.gemacast

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.atomic.AtomicLong

/**
 * Owns the process-global STREAM_MUSIC mute/restore contract for microphone
 * capture, including the short A2DP output-rebuild hold.
 *
 * The state is intentionally centralized: quick stop/start taps can overlap a
 * previous capture's end cue and restore thread, so ownership, generation and
 * pending volume must be checked under one lock instead of being spread across
 * worker threads. A capture instance acts as the owner token; only the current
 * owner may unmute/restore, and every ownership change advances the generation
 * so stale restore/SCO-mute threads stop acting.
 */
internal class MicrophoneMediaVolume(
    private val appContext: Context,
    private val audioManager: AudioManager,
    private val tag: String,
    private val isCaptureRunning: () -> Boolean,
    private val hasBluetoothOutput: () -> Boolean,
) {
    companion object {
        private const val VOLUME_PREFS = "audiogo_mic_volume"
        private const val KEY_LAST_VOLUME = "last_known_volume"
        private const val KEY_MUTE_OWNED = "mute_owned"
        private const val A2DP_MEDIA_RESTORE_MAX_HOLD_MS = 6_000L
        private val a2dpMediaRestoreGate = Object()
        @Volatile private var a2dpMediaRestoreHeld = false
        @Volatile private var a2dpMediaRestoreHoldGeneration = -1L

        @Volatile private var lastKnownMediaVolume = 0
        @Volatile private var savedMuteOwned = false
        @Volatile private var volumePrefsLoaded = false
        @Volatile private var mediaRestorePendingUntil = 0L
        private val mediaVolumeLock = Any()
        @Volatile private var savedMediaVolume: Int? = null
        private var mediaMuteOwner: MicrophoneMediaVolume? = null
        private val mediaVolumeGeneration = AtomicLong(0)

        /**
         * HyperOS reroutes the still-running Oboe AudioTrack to the phone
         * speaker while A2DP is disconnected for the post-mic profile
         * reconnect. Keep STREAM_MUSIC at 0 until GemaCastService confirms the
         * new output stream is back on A2DP.
         */
        fun holdMediaRestoreForA2dp(reason: String) {
            synchronized(a2dpMediaRestoreGate) {
                val generation = mediaVolumeGeneration.get()
                if (a2dpMediaRestoreHeld && a2dpMediaRestoreHoldGeneration == generation) {
                    return
                }
                a2dpMediaRestoreHeld = true
                a2dpMediaRestoreHoldGeneration = generation
                Log.i("GemaCastMic", "A2DP media restore held (generation=$generation): $reason")
            }
        }

        fun releaseMediaRestoreHold(reason: String) {
            synchronized(a2dpMediaRestoreGate) {
                if (!a2dpMediaRestoreHeld) return
                val generation = a2dpMediaRestoreHoldGeneration
                a2dpMediaRestoreHeld = false
                a2dpMediaRestoreHoldGeneration = -1L
                a2dpMediaRestoreGate.notifyAll()
                Log.i("GemaCastMic", "A2DP media restore hold released (generation=$generation): $reason")
            }
        }

        fun isMediaRestoreHeldForA2dp(): Boolean = a2dpMediaRestoreHeld
    }

    @Volatile private var scoMuteThread: Thread? = null

    val isMutedByCapture: Boolean
        get() = synchronized(mediaVolumeLock) { savedMediaVolume != null }

    /** Undo AudioGo's mute while keeping the original value for the next mute. */
    fun unmuteForCue() {
        val original: Int
        synchronized(mediaVolumeLock) {
            if (mediaMuteOwner !== this) return
            original = savedMediaVolume ?: return
            savedMediaVolume = null
            mediaMuteOwner = null
            mediaRestorePendingUntil = 0L
            mediaVolumeGeneration.incrementAndGet()
        }
        try {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, original, 0)
            if (original > 0) persistVolumeState(original, false)
            Log.i(tag, "Media unmuted for fallback start cue -> $original")
        } catch (error: Exception) {
            Log.w(tag, "Could not unmute media for fallback cue", error)
        }
    }

    private fun ensureVolumePrefsLoaded() {
        if (volumePrefsLoaded) return
        synchronized(mediaVolumeLock) {
            if (volumePrefsLoaded) return
            try {
                val prefs = appContext.getSharedPreferences(VOLUME_PREFS, Context.MODE_PRIVATE)
                val last = prefs.getInt(KEY_LAST_VOLUME, 0)
                if (last > 0) lastKnownMediaVolume = last
                savedMuteOwned = prefs.getBoolean(KEY_MUTE_OWNED, false)
            } catch (_: Exception) {}
            volumePrefsLoaded = true
        }
    }

    private fun persistVolumeState(volume: Int, muteOwned: Boolean) {
        if (volume > 0) lastKnownMediaVolume = volume
        savedMuteOwned = muteOwned
        try {
            val editor = appContext.getSharedPreferences(VOLUME_PREFS, Context.MODE_PRIVATE).edit()
            if (volume > 0) editor.putInt(KEY_LAST_VOLUME, volume)
            editor.putBoolean(KEY_MUTE_OWNED, muteOwned)
            editor.apply()
        } catch (_: Exception) {}
    }

    fun muteForCapture() {
        synchronized(mediaVolumeLock) {
            if (savedMediaVolume != null) {
                if (mediaMuteOwner !== this) {
                    // The previous capture is still running its end cue. Keep
                    // the phone muted, take ownership, and bump the generation
                    // so its retry handlers cannot restore media mid-capture.
                    mediaMuteOwner = this
                    mediaVolumeGeneration.incrementAndGet()
                    mediaRestorePendingUntil = 0L
                    persistVolumeState(savedMediaVolume ?: 0, true)
                    Log.i(tag, "Media mute ownership transferred to new capture")
                }
                return
            }
            try {
                ensureVolumePrefsLoaded()
                val observed = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                val pendingOurs = observed == 0 &&
                    lastKnownMediaVolume > 0 &&
                    (mediaRestorePendingUntil > SystemClock.elapsedRealtime() || savedMuteOwned)
                var original = when {
                    observed > 0 -> observed
                    pendingOurs -> lastKnownMediaVolume
                    else -> observed
                }
                if (observed == 0 && original == 0 && lastKnownMediaVolume == 0 && hasBluetoothOutput()) {
                    // Recover a phone left at 0 by an older build or by MIUI's
                    // stale bt_a2dp bucket. 30 is the normal glasses media level.
                    original = 30
                    Log.i(tag, "Media volume was stuck at 0; will restore 30 after capture")
                }
                savedMediaVolume = original
                mediaMuteOwner = this
                mediaVolumeGeneration.incrementAndGet()
                mediaRestorePendingUntil = 0L
                if (original > 0) persistVolumeState(original, true)
                if (observed != 0 && original > 0) {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
                    Log.i(tag, "Media muted $original -> 0 for microphone capture")
                } else if (observed == 0 && original > 0) {
                    // Previous capture's restore has not run yet or MIUI left the
                    // A2DP bucket at 0. Keep it muted; remember the real level.
                    Log.i(tag, "Media already 0; will restore $original after capture")
                }
            } catch (error: Exception) {
                Log.w(tag, "Could not mute media for microphone capture", error)
            }
            Unit
        }
    }

    /**
     * MIUI may keep a separate bt_sco_hs volume bucket (older versions left it
     * at 30). Once the communication device is actually SCO, force STREAM_MUSIC
     * to 0 again so the 8/16 kHz call route never becomes audible.
     */
    fun forceMuteWhileScoAsync() {
        val owner = this
        val generation: Long
        synchronized(mediaVolumeLock) {
            if (savedMediaVolume == null || mediaMuteOwner !== owner) return
            generation = mediaVolumeGeneration.get()
        }
        val thread = Thread({
            val stillOwner = {
                synchronized(mediaVolumeLock) {
                    savedMediaVolume != null &&
                        mediaMuteOwner === owner &&
                        mediaVolumeGeneration.get() == generation
                }
            }
            if (!stillOwner()) return@Thread
            try {
                val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                if (current == 0 || !stillOwner()) return@Thread
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
                Log.i(tag, "SCO media bucket forced $current -> 0")
            } catch (error: Exception) {
                Log.w(tag, "Could not force-mute media on SCO route", error)
            }
        }, "GemaCast-ScoMute")
        thread.isDaemon = true
        scoMuteThread = thread
        thread.start()
    }

    /**
     * Must run AFTER clearCommunicationDevice()/mode restore so the volume is
     * written to the real active output bucket (bt_a2dp / speaker), not to the
     * dying SCO bucket. Runs on its own thread because MIUI's volume getters
     * block while SCO is being torn down, and keeps watching long enough for
     * the delayed A2DP switch so glasses never stay stuck at volume 0.
     */
    fun restoreAfterCapture() {
        // Let an in-flight SCO bucket mute finish first so it can never land
        // after our restore and leave the phone stuck at volume 0.
        val pendingScoMute = scoMuteThread
        scoMuteThread = null
        if (pendingScoMute != null && pendingScoMute !== Thread.currentThread()) {
            try { pendingScoMute.join(900) } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        val original: Int
        val generation: Long
        synchronized(mediaVolumeLock) {
            // A newer capture may own the mute already; never clear or restore
            // against it.
            if (mediaMuteOwner !== this) return
            original = savedMediaVolume ?: return
            savedMediaVolume = null
            mediaMuteOwner = null
            generation = mediaVolumeGeneration.get()
        }
        if (original <= 0) {
            mediaRestorePendingUntil = 0L
            persistVolumeState(0, false)
            return
        }
        mediaRestorePendingUntil = SystemClock.elapsedRealtime() + 20_000L
        val restoreThread = Thread({
            // Do not restore STREAM_MUSIC while the A2DP profile is torn down
            // for the post-mic reconnect: the old Oboe track would briefly play
            // on the phone speaker. Released by GemaCastService after the new
            // output stream is bound to A2DP (bounded by a safety timeout).
            synchronized(a2dpMediaRestoreGate) {
                if (a2dpMediaRestoreHeld && a2dpMediaRestoreHoldGeneration == generation) {
                    val holdDeadline = SystemClock.elapsedRealtime() + A2DP_MEDIA_RESTORE_MAX_HOLD_MS
                    Log.i(tag, "Media volume restore waiting for A2DP output rebuild")
                    while (a2dpMediaRestoreHeld && a2dpMediaRestoreHoldGeneration == generation) {
                        if (isCaptureRunning() || mediaVolumeGeneration.get() != generation) return@Thread
                        val remaining = holdDeadline - SystemClock.elapsedRealtime()
                        if (remaining <= 0L) {
                            Log.w(tag, "A2DP media restore hold timed out; restoring on current route")
                            if (a2dpMediaRestoreHoldGeneration == generation) {
                                a2dpMediaRestoreHeld = false
                                a2dpMediaRestoreHoldGeneration = -1L
                            }
                            break
                        }
                        try {
                            a2dpMediaRestoreGate.wait(remaining)
                        } catch (_: InterruptedException) {
                            return@Thread
                        }
                    }
                    Log.i(tag, "Media volume restore resumed after A2DP hold")
                }
            }
            val stages = longArrayOf(0, 150, 400, 800, 1300, 2000, 3000, 4500, 6500, 9000, 12000, 15000, 18000, 20000)
            val restoreStartedAt = SystemClock.elapsedRealtime()
            var lastDelay = 0L
            var confirmedAt = 0L
            var scoWaitLogged = false
            for (delay in stages) {
                val wait = delay - lastDelay
                if (wait > 0) {
                    try { Thread.sleep(wait) } catch (_: InterruptedException) { return@Thread }
                }
                lastDelay = delay
                if (isCaptureRunning() || mediaVolumeGeneration.get() != generation) return@Thread
                val scoOn = try {
                    @Suppress("DEPRECATION")
                    audioManager.isBluetoothScoOn
                } catch (_: Exception) {
                    false
                }
                if (scoOn) {
                    if (!scoWaitLogged) {
                        scoWaitLogged = true
                        Log.i(tag, "Media volume restore waiting for SCO to release")
                    }
                    continue
                }
                try {
                    val before = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    val now = SystemClock.elapsedRealtime()
                    val maxVolume = try {
                        audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    } catch (_: Exception) {
                        0
                    }
                    if (confirmedAt > 0L && before != original && before != 0) {
                        if (MediaVolumeRestorePolicy.looksLikeVoiceExitReset(
                                before,
                                original,
                                maxVolume,
                                now - restoreStartedAt,
                            )
                        ) {
                            // HyperOS resets STREAM_MUSIC to index 30 after the
                            // Bluetooth voice cue's "voice activity inactive"
                            // event. That packet can arrive after our first
                            // restore; keep fighting it inside the short grace
                            // window instead of treating it as a user change.
                            confirmedAt = 0L
                            Log.i(
                                tag,
                                "Media volume reset by voice-exit to $before; restoring $original again",
                            )
                        } else {
                            // The user changed volume after we restored it: respect it.
                            mediaRestorePendingUntil = 0L
                            persistVolumeState(before, false)
                            Log.i(tag, "Media volume changed by user to $before; stopping restore")
                            return@Thread
                        }
                    }
                    if (before != original) {
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, original, 0)
                    }
                    val after = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    if (before != original || delay == 0L) {
                        Log.i(tag, "Media volume restore[+${delay}ms]: $before -> $after (target $original)")
                    }
                    if (after == original) {
                        persistVolumeState(original, false)
                        if (confirmedAt == 0L) {
                            confirmedAt = now
                        } else if (now - confirmedAt >= 1_500L) {
                            mediaRestorePendingUntil = 0L
                            Log.i(tag, "Media volume restore stable at $original")
                            return@Thread
                        }
                    } else {
                        confirmedAt = 0L
                        persistVolumeState(original, true)
                    }
                } catch (error: Exception) {
                    Log.w(tag, "Could not restore media volume after mic stop", error)
                }
            }
            // If volume is still 0 after 20 s keep the owned flag so the next
            // capture recovers from lastKnownMediaVolume instead of saving 0.
            persistVolumeState(original, lastKnownMediaVolume > 0)
        }, "GemaCast-MediaRestore")
        restoreThread.isDaemon = true
        restoreThread.start()
    }
}