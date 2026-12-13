package app.tiviate.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.ui.PlayerView
import app.tiviate.data.AppSettings
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import okhttp3.OkHttpClient

/**
 * Media3 ExoPlayer tuned for live IPTV on TV boxes: hardware decoding with fallback, fast start,
 * live speed pinned at 1.0×, automatic reconnect with backoff and a stall watchdog.
 * Must be used from the main thread.
 */
@OptIn(UnstableApi::class)
class Media3Engine(
    private val context: Context,
    private val http: OkHttpClient,
    private var settings: AppSettings,

    private val watchdog: StallWatchdog = StallWatchdog(),
) : PlaybackEngine {

    private data class Request(
        val url: String,
        val headers: Map<String, String>,
        val userAgent: String,
        val channelKey: String,
        val forcedMime: String? = null,
        /** The other format (.ts <-> .m3u8) was already tried for this channel. */
        val triedOtherFormat: Boolean = false,
        /** The channel's own link from the playlist (url may be the other format, after a fallback). */
        val originalUrl: String = url,
        /** The stream has played at least once: later errors reconnect to the same link, no format guessing. */
        val played: Boolean = false,
        /** Decided when it first plays: a film (fixed length), not live. A live list that later ends stays live. */
        val film: Boolean = false,
        /** An archive link was checked once its window was known (did the server ignore the archive query?). */
        val archiveChecked: Boolean = false,
        /** Resume point of a film, used for the first connection only. */
        val startAtMs: Long = 0,
        val drm: DrmSpec? = null,
        /** The stream type the playlist states (e.g. DASH for a link without ".mpd"). */
        val manifestMime: String? = null,
        /** Links still to try while nothing has played yet. */
        val alternatives: List<String> = emptyList(),
        val subtitle: ExternalSubtitle? = null,
    )

    /** Channels that only played in the other format: later tunes go straight to it (this run of the app). */
    private val workingUrl = HashMap<String, String>()

    private val main = Handler(Looper.getMainLooper())
    private val _state = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = _state

    private var request: Request? = null

    /** Sound against picture, µs (+ = sound later); read by the audio sink on the playback thread. */
    @Volatile private var audioOffsetUs: Long = settings.audioOffsetMs * 1_000L
    private var surroundChecked = false
    private var subtitlesChecked = false
    /** The channel's tracks as last written to the log: each change once (a report shows what played). */
    private var tracksNoted: String? = null
    /** Rewind live TV (Settings → Playback): the buffer on the device, and which link it holds (or couldn't). */
    private var liveBuffer: LiveBuffer? = null
    private var bufferedLink: String? = null
    private var bufferedLocal: String? = null
    /**
     * TV-05c: links that couldn't be buffered, with why and when. Each is tried once, not on every tune: the player
     * waits for the buffer before it starts, so a link that fails again would keep the picture black each time. Only a
     * link that was too slow to start gets another try, after [BUFFER_RETRY_MS].
     */
    private val noBuffer = java.util.concurrent.ConcurrentHashMap<String, Pair<LiveBuffer.Failure?, Long>>()
    private fun bufferBlocked(url: String): Boolean {
        val (why, at) = noBuffer[url] ?: return false
        return why != LiveBuffer.Failure.TIMEOUT || SystemClock.elapsedRealtime() - at < BUFFER_RETRY_MS
    }
    /** An HLS link that listed no sound: started again reading the stream itself instead of trusting its playlist. */
    private var hlsReadStream: String? = null
    private val bufferScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)

    /** Reddit (Mi Box S): MPEG-TS streams don't state their frame rate, so "Match refresh rate" measures it. */
    private val frameRateMeter = FrameRateMeter()

    /** "Select surround audio track by default": once per channel, switch to a 5.1/7.1 track if there is one. */
    private fun preferSurround(tracks: Tracks) {
        val groups = tracks.groups
        if (groups.none { it.type == C.TRACK_TYPE_AUDIO }) return
        surroundChecked = true
        val current = tracks.selectedFormat(C.TRACK_TYPE_AUDIO)
        if ((current?.channelCount ?: 0) >= 6) return
        for (group in groups) {
            if (group.type != C.TRACK_TYPE_AUDIO) continue
            for (i in 0 until group.length) {
                val f = group.getTrackFormat(i)
                if (group.isTrackSupported(i) && f.channelCount >= 6 && (current?.language == null || f.language == current.language)) {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i)).build()
                    return
                }
            }
        }
    }

    /** English channels: once per channel, show an English (or unlabelled) subtitle track if the stream has one. */
    private fun englishChannelSubtitles(tracks: Tracks) {
        val audio = tracks.selectedFormat(C.TRACK_TYPE_AUDIO) ?: return
        subtitlesChecked = true
        if (!autoSubtitles(audio.language, settings.englishSubtitles, settings.subtitlesForAll)) return
        // Closed captions only when chosen: they would otherwise cover every US channel that carries them.
        val texts = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
            .flatMap { g -> (0 until g.length).filter { g.isTrackSupported(it) && !isClosedCaptions(g.getTrackFormat(it)) }.map { g to it } }
        val pick = pickSubtitle(texts.map { (g, i) -> g.getTrackFormat(i).language }) ?: return
        val (group, index) = texts[pick]
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, index)).build()
    }

    /** Called when a stream ends; returning true means the caller takes over (no reconnect). */
    var onEnded: (() -> Boolean)? = null

    /** The stream failed for good; true = the caller takes over and calls [showIssue] if nothing else plays. */
    var onGiveUp: ((PlaybackIssue, String?) -> Boolean)? = null

    /** The caller is finding another link: the spinner stays although the player is idle. */
    private var handingOver = false

    /** The link the next (re)connection will use. */
    val currentUrl: String? get() = request?.url

    /** How many times a stream connection was (re)opened; lets tests prove the guide never re-tunes. */
    var startCount: Int = 0
        private set
    private var pausedAtMs: Long? = null
    private var boundView: PlayerView? = null

    private val retryRunnable = Runnable { startCurrent(keepPlace = true) }
    private val reconnector: Reconnector = Reconnector(
        watchdog,
        schedule = { delay, issue ->
            _state.update { it.copy(isBuffering = true, retrying = reconnector.attempt, notice = if (issue.longRetry) BUSY_NOTICE else null) }
            main.postDelayed(retryRunnable, delay)
        },
        giveUp = { issue, detail -> gaveUp(issue, detail) },
    )

    internal fun gaveUp(issue: PlaybackIssue, detail: String?) {
        handingOver = true // set before stop(): its idle event must not hide the spinner
        player.stop() // a stalled stream still holds the account's connection
        when {
            onGiveUp?.invoke(issue, detail) != true -> showIssue(issue, detail)
            handingOver -> _state.update { it.copy(isBuffering = true, retrying = 0, notice = null) } // not answered at once: still looking
        }
    }

    /** The error card for [issue]. */
    fun showIssue(issue: PlaybackIssue, detail: String?) {
        handingOver = false
        _state.update {
            it.copy(isBuffering = false, isPlaying = false, issue = issue, issueDetail = detail, error = issue.title, notice = null, retrying = 0)
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            val p = player
            if (request != null && pausedAtMs == null) {
                reconnector.onSample(SystemClock.elapsedRealtime(), p.isPlaying, p.playbackState == Player.STATE_BUFFERING, p.currentPosition)
            }
            main.postDelayed(this, 1_000)
        }
    }

    val audioOnly = MutableStateFlow(false)
    val radioTitle = MutableStateFlow("")
    val radioArtist = MutableStateFlow("")
    val radioArt = MutableStateFlow<ByteArray?>(null)
    private var frameSerial = 0L
    private var beforeSeek = 0L
    private var copying = false

    // Only copy an already rendered frame of the current, unprotected stream.
    // The calling effect is cancelled on each new target, channel change or dismissal.
    suspend fun seekPicture(): android.graphics.Bitmap? {
        val original = request ?: return null
        if (original.drm != null || !settings.seekPictures || copying) return null
        val source = boundView?.videoSurfaceView as? android.view.SurfaceView ?: return null
        val token = beforeSeek
        kotlinx.coroutines.delay(135)
        var tries = 0
        while ((frameSerial <= token || player.playbackState != Player.STATE_READY) && tries++ < 25) {
            if (request !== original) return null
            kotlinx.coroutines.delay(40)
        }
        if (frameSerial <= token || token != beforeSeek || copying || request !== original ||
            player.playbackState != Player.STATE_READY || !source.isAttachedToWindow || !source.holder.surface.isValid ||
            player.videoFormat?.drmInitData != null || player.videoFormat == null) return null
        val bitmap = android.graphics.Bitmap.createBitmap(256, 144, android.graphics.Bitmap.Config.ARGB_8888)
        return kotlinx.coroutines.suspendCancellableCoroutine<android.graphics.Bitmap?> { continuation ->
            copying = true
            try {
                android.view.PixelCopy.request(source, bitmap, { result ->
                    copying = false
                    val valid = result == android.view.PixelCopy.SUCCESS && original === request &&
                        source === boundView?.videoSurfaceView && token == beforeSeek
                    if (continuation.isActive) continuation.resumeWith(Result.success(if (valid) bitmap else null))
                }, main)
            } catch (_: RuntimeException) {
                copying = false
                continuation.resumeWith(Result.success(null))
            }
        }
    }

    private val listener = object : Player.Listener {
        override fun onRenderedFirstFrame() { frameSerial++ }

        override fun onMediaMetadataChanged(metadata: androidx.media3.common.MediaMetadata) {
            radioTitle.value = metadata.title?.toString()?.take(240).orEmpty()
            radioArtist.value = metadata.artist?.toString()?.take(160).orEmpty()
            radioArt.value = metadata.artworkData?.takeIf { it.size <= 1024 * 1024 }
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) = checkArchiveWindow(timeline)

        override fun onPlaybackStateChanged(playbackState: Int) {
            _state.update { it.copy(isBuffering = playbackState == Player.STATE_BUFFERING || handingOver) }
            // Live TV never "ends": the provider closed the connection (or the HLS list ended), so reconnect
            // instead of leaving a frozen picture with no spinner.
            if (playbackState == Player.STATE_ENDED && request != null && pausedAtMs == null && onEnded?.invoke() != true) {
                reconnector.onIssue(PlaybackIssue.NO_CONNECTION, "Stream ended")
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                reconnector.onPlaying()
                request?.let {
                    if (!it.played) {
                        // The settings that change what is heard, for a report on a silent channel (TOX3 reports).
                        val how = listOfNotNull(
                            if (settings.liveRewind) "rewind" else null, if (settings.tunneling) "tunneling" else null,
                            if (settings.audioPassthrough) null else "passthrough off", if (settings.preferSoftwareAudio) "software audio" else null,
                            if (settings.matchRefreshRate) "refresh rate match" else null,
                        ).joinToString(", ")
                        app.tiviate.data.EventLog.note("Player", "Playing ${app.tiviate.data.Logs.archiveForm(it.url)}" + if (how.isEmpty()) "" else " ($how)")
                        val film = player.isCurrentMediaItemSeekable && !player.isCurrentMediaItemLive && player.duration != C.TIME_UNSET
                        request = it.copy(played = true, film = film)
                    }
                }
            }
            _state.update {
                it.copy(
                    isPlaying = isPlaying,
                    error = if (isPlaying) null else it.error,
                    issue = if (isPlaying) null else it.issue,
                    retrying = if (isPlaying) 0 else it.retrying,
                    notice = if (isPlaying) null else it.notice,
                )
            }
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            _state.update { it.copy(videoWidth = videoSize.width, videoHeight = videoSize.height) }
        }

        override fun onTracksChanged(tracks: Tracks) {
            if (settings.preferSurround && !surroundChecked) preferSurround(tracks)
            if (!subtitlesChecked) englishChannelSubtitles(tracks)
            if (!tracks.isEmpty) describeTracks(tracks).takeIf { it != tracksNoted }?.let { tracksNoted = it; app.tiviate.data.EventLog.note("Player", "Tracks: $it") }
            // Raima (TOX3, reports #152 #153): HD channels played without sound, no audio track at all. Their HLS playlist names only
            // the video codec, and Media3's quick start believes it. Once per link: start again, reading the stream itself.
            val r = request
            if (r != null && hlsReadStream != r.url && player.currentMediaItem?.localConfiguration?.mimeType == androidx.media3.common.MimeTypes.APPLICATION_M3U8 &&
                tracks.groups.any { it.type == C.TRACK_TYPE_VIDEO } && tracks.groups.none { it.type == C.TRACK_TYPE_AUDIO }
            ) {
                hlsReadStream = r.url
                app.tiviate.data.EventLog.note("Player", "No sound track listed: reading the stream itself")
                main.post { startCurrent(keepPlace = true) }
                return
            }
            val video = tracks.selectedFormat(C.TRACK_TYPE_VIDEO)
            val audio = tracks.selectedFormat(C.TRACK_TYPE_AUDIO)
            audioOnly.value = audio != null && tracks.groups.none { it.type == C.TRACK_TYPE_VIDEO }
            _state.update {
                it.copy(frameRate = video?.frameRate?.takeIf { f -> f > 0 } ?: it.frameRate, audioLabel = audio?.let(::audioBadge))
            }
        }

        override fun onPlayerError(error: PlaybackException) = handleError(error)
    }

    // Declared after the listener/runnables above: Kotlin initialises properties in order.
    private var nextRadio = false
    private var radioMode = false
    private var radioSequence = 0L
    private var pendingAudioMs: Long? = null

    internal fun nextLiveChannel(c: app.tiviate.data.db.ChannelEntity) {
        val n = c.name.lowercase()
        val path = c.streamUrl.substringBefore('?').lowercase()
        nextRadio = c.radio || c.groupName.orEmpty().contains("radio", true) ||
            c.groupName.orEmpty().contains("радио", true) || n.startsWith("radio ") ||
            n.startsWith("радио ") || n.endsWith(" radio") || n.endsWith(" fm") ||
            listOf(".mp3", ".aac", ".ogg", ".flac").any { path.endsWith(it) }
    }

    private fun switchRadioMode() {
        val target = nextRadio
        nextRadio = false
        radioSequence++
        pendingAudioMs = if (target) android.os.SystemClock.elapsedRealtime() else null
        if (radioMode == target) return
        radioMode = target
        liveBuffer?.clear()
        bufferedLink = null
        bufferedLocal = null
        player.removeListener(listener)
        player.release()
        player = buildPlayer(settings)
        boundView?.player = player
    }

    var player: ExoPlayer = buildPlayer(settings)
        private set

    init {
        applyPreferences(settings)
        main.post(tick)
    }

    /**
     * "For all channels" choices: the preferred audio language, and subtitles on (with a language)
     * or off. Per-channel picks are overrides that a channel change clears again.
     */
    private fun applyPreferences(s: AppSettings) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverrides()
            .setPreferredAudioLanguages(*listOfNotNull(s.preferredAudioLanguage).toTypedArray())
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, radioMode)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, radioMode || !s.subtitlesForAll)
            .setPreferredTextLanguages(*listOfNotNull(s.preferredTextLanguage.takeIf { s.subtitlesForAll }).toTypedArray())
            .setSelectUndeterminedTextLanguage(s.subtitlesForAll)
            // Highest quality by default; "automatic" lets the stream drop to a lower one on a slow connection.
            .setForceHighestSupportedBitrate(s.highestQuality && !s.hdProfile)
            .apply { if (s.hdProfile) { setMaxVideoSize(1920, 1080); setMaxVideoFrameRate(60) } }
            .build()
    }

    private fun buildPlayer(s: AppSettings): ExoPlayer {
        val renderers = object : DefaultRenderersFactory(context) {
            // Audio sync: the picture follows the audio clock, so shifting the reported clock shifts sound against picture.
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean): AudioSink? {
                val sink = if (s.audioPassthrough) {
                    super.buildAudioSink(context, enableFloatOutput, enableAudioOutputPlaybackParams) ?: return null
                } else {
                    // "Audio passthrough" off: the sink claims plain stereo PCM only, so Dolby/DTS are decoded here (FFmpeg if need be).
                    @Suppress("DEPRECATION")
                    androidx.media3.exoplayer.audio.DefaultAudioSink.Builder()
                        .setAudioCapabilities(androidx.media3.exoplayer.audio.AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
                        .build()
                }
                return object : ForwardingAudioSink(sink) {
                    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
                        return shiftAudioClock(super.getCurrentPositionUs(sourceEnded), audioOffsetUs)
                    }
                }
            }
        }
            .setEnableDecoderFallback(true)
            // FFmpeg audio only when the device has no decoder for the track (AC3/DTS on many TV chips).
            .setExtensionRendererMode(if (s.preferSoftwareAudio || softwareAudio) DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        if (s.preferSoftwareDecoder) renderers.setMediaCodecSelector(SOFTWARE_FIRST)

        val preset = if (s.hdProfile) app.tiviate.data.BufferPreset.SMALL else s.bufferPreset
        val loadControl = DefaultLoadControl.Builder()
            .apply { if (radioMode) setBufferDurationsMs(3000, 12000, 400, 1200)
                else setBufferDurationsMs(preset.minMs, preset.maxMs, preset.startMs, preset.restartMs) }
            .apply { if (s.hdProfile) setTargetBufferBytes(24 * 1024 * 1024) }
            .setPrioritizeTimeOverSizeThresholds(!s.hdProfile)
            .build()
        val trackSelector = DefaultTrackSelector(context).apply {
            setParameters(buildUponParameters().setTunnelingEnabled(s.tunneling && !s.videoTextureView)) // tunnelling needs a SurfaceView
        }
        return ExoPlayer.Builder(context, renderers)
            .setLoadControl(loadControl)
            .setTrackSelector(trackSelector)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                /* handleAudioFocus = */ true,
            )
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                videoChangeFrameRateStrategy = frameRateStrategy(s)
                // shortcut: tunnelled playback reports no frames here, so a TS stream's rate stays unknown with tunnelling on.
                setVideoFrameMetadataListener { presentationTimeUs, _, format, _ ->
                    if (format.frameRate <= 0) frameRateMeter.onFrame(presentationTimeUs)?.let { fps ->
                        if (_state.value.frameRate != fps) _state.update { s -> s.copy(frameRate = fps) }
                    }
                }
                playWhenReady = true
                addListener(listener)
                if (radioMode) addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
                    override fun onAudioPositionAdvancing(
                        eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                        playoutStartSystemTimeMs: Long
                    ) {
                        val start = pendingAudioMs ?: return
                        val timeline = eventTime.timeline
                        if (eventTime.windowIndex !in 0 until timeline.windowCount) return
                        val item = timeline.getWindow(eventTime.windowIndex, androidx.media3.common.Timeline.Window()).mediaItem
                        if (item.mediaId != "moj-radio-$radioSequence") return
                        pendingAudioMs = null
                        android.util.Log.i("MojRadio", "request_to_audio_ms=" + (android.os.SystemClock.elapsedRealtime() - start))
                    }
                })
            }
    }

    /**
     * The video asks the screen for its frame rate only with "Match refresh rate" on. Asked by default, Android 14 TVs
     * with QMS (Google TV Streamer) switched the refresh rate on every channel and the picture froze while the sound
     * went on (Reddit: two Streamer viewers, and "A14 QMS: audio plays, video does not").
     */
    private fun frameRateStrategy(s: AppSettings) =
        if (s.matchRefreshRate) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF

    /** Rebuilds the player when buffer/decoder/tunneling settings change, resuming the current channel. */
    fun reconfigure(newSettings: AppSettings) {
        val needsRebuild = newSettings.hdProfile != settings.hdProfile || newSettings.bufferPreset != settings.bufferPreset ||
            newSettings.preferSoftwareDecoder != settings.preferSoftwareDecoder ||
            newSettings.preferSoftwareAudio != settings.preferSoftwareAudio ||
            newSettings.audioPassthrough != settings.audioPassthrough ||
            newSettings.tunneling != settings.tunneling ||
            newSettings.videoTextureView != settings.videoTextureView
        val prefsChanged = newSettings.preferredAudioLanguage != settings.preferredAudioLanguage ||
            newSettings.subtitlesForAll != settings.subtitlesForAll ||
            newSettings.preferredTextLanguage != settings.preferredTextLanguage ||
            newSettings.highestQuality != settings.highestQuality
        audioOffsetUs = newSettings.audioOffsetMs * 1_000L
        settings = newSettings
        player.videoChangeFrameRateStrategy = frameRateStrategy(newSettings)
        if (!needsRebuild) {
            if (prefsChanged) applyPreferences(newSettings)
            return
        }
        player.removeListener(listener)
        player.release()
        player = buildPlayer(newSettings)
        applyPreferences(newSettings)
        boundView?.player = player
        if (request != null) startCurrent(keepPlace = true)
    }

    override fun play(
        url: String, headers: Map<String, String>, userAgent: String, channelKey: String, startAtMs: Long, drm: DrmSpec?, manifestMime: String?,
        alternatives: List<String>, subtitle: ExternalSubtitle?, quick: Boolean,
    ) {
        main.removeCallbacks(retryRunnable)
        switchRadioMode()
        audioOnly.value = false
        radioTitle.value = ""
        radioArtist.value = ""
        radioArt.value = null
        main.removeCallbacks(archiveSeekRunnable)
        pendingArchiveMs = null
        setScrubbing(false) // MojTv: a new channel never starts held by the scrub mode
        request = Request(
            workingUrl[channelKey]?.takeIf { StreamFallback.otherFormat(it) == url } ?: url, headers, userAgent, channelKey,
            originalUrl = url, startAtMs = startAtMs, drm = drm, manifestMime = manifestMime, alternatives = alternatives, subtitle = subtitle,
        )
        reconnector.reset()
        reconnector.quick = quick
        pausedAtMs = null
        applyPreferences(settings) // a new channel starts from the "for all channels" choices
        surroundChecked = false
        subtitlesChecked = false
        tracksNoted = null
        frameRateMeter.reset()
        if (player.playbackParameters.speed != 1f) player.setPlaybackSpeed(1f) // a film's speed never carries over
        _state.value = PlaybackState(channelKey = channelKey, isBuffering = true)
        startCurrent()
    }

    /** A film keeps its place when reconnecting or resuming after a long pause. */
    private fun isFilm(): Boolean = request?.film == true || archiveSpan != null

    private fun startCurrent(keepPlace: Boolean = false) {
        val r = request ?: return
        handingOver = false
        // A film reconnecting mid-way carries on where it was (at its end it starts again, as before).
        val place = if (keepPlace && isFilm() && player.playbackState != Player.STATE_ENDED) player.currentPosition
            else r.startAtMs.takeIf { it > 0 && !r.played }
                // An archive starts at the programme's start: some servers hand it as a list the player reads as live, whose
                // default place is its live end, "now" (GitHub #16, EDEM). 1 ms, not 0: Media3 reads a start of 0 as "no start given".
                ?: 1L.takeIf { archiveSpan != null }
        // (A reconnecting archive stays where it was too: starting over would replay what was seen.)
        startCount++
        main.removeCallbacks(retryRunnable)
        reconnector.onStarted()
        // A player-side client: same pool as the app's, plus the catch-up end tag (see SealCatchupInterceptor).
        val network = OkHttpDataSource.Factory(http.newBuilder().addInterceptor(SealCatchupInterceptor()).build())
            .setUserAgent(r.userAgent)
            .setDefaultRequestProperties(r.headers)
        // Links go over the network; recordings (file://) and picked files (content://) are read locally.
        // Stalker portal channels are stored as stalker:// links: each connect (and reconnect) asks the portal for a fresh one.
        val dataSource = androidx.media3.datasource.ResolvingDataSource.Factory(androidx.media3.datasource.DefaultDataSource.Factory(context, network)) { spec ->
            val proxied = UdpProxy.rewrite(spec.uri.toString(), settings.udpProxy)
            if (proxied != spec.uri.toString()) spec.withUri(android.net.Uri.parse(proxied))
            else if (spec.uri.scheme != app.tiviate.data.stalker.StalkerLinks.SCHEME) spec
            else spec.withUri(android.net.Uri.parse(app.tiviate.data.stalker.StalkerLinks.resolve(spec.uri.toString()) ?: throw java.io.IOException("The portal gave no link for this channel")))
                .withAdditionalHeaders(app.tiviate.data.stalker.StalkerLinks.headers(spec.uri.toString()))
        }
        // Rewind live TV: an ordinary live link plays from the buffer once it has a few seconds (else as usual).
        val local = if (!radioMode && bufferable(r)) bufferedLocal?.takeIf { bufferedLink == r.url && liveBuffer?.alive == true } ?: run { startBuffer(r); return } else null
        val item = MediaItem.Builder()
            .apply { if (radioMode) setMediaId("moj-radio-$radioSequence") }
            .setUri(local ?: r.url)
            .setMimeType(if (local != null) androidx.media3.common.MimeTypes.APPLICATION_M3U8 else r.forcedMime ?: r.manifestMime ?: StreamType.mimeFromUrl(r.url))
            .setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setMinPlaybackSpeed(1f).setMaxPlaybackSpeed(1f).build())
            .apply {
                r.subtitle?.let { s ->
                    val mime = if (s.path.endsWith(".vtt", ignoreCase = true)) androidx.media3.common.MimeTypes.TEXT_VTT else androidx.media3.common.MimeTypes.APPLICATION_SUBRIP
                    setSubtitleConfigurations(
                        listOf(
                            MediaItem.SubtitleConfiguration.Builder(android.net.Uri.fromFile(java.io.File(s.path)))
                                .setMimeType(mime).setLanguage(s.language).setLabel(s.label).setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build(),
                        ),
                    )
                }
            }
            .build()
        val factory = DefaultMediaSourceFactory(dataSource, EXTRACTORS)
        r.drm?.let { spec -> val manager = DrmSupport.sessionManager(spec, network); factory.setDrmSessionManagerProvider { manager } }
        // A kind of link this build has no player part for (rtsp://, Smooth Streaming): the error card, not a crash (report #132).
        val source = try {
            if (hlsReadStream == r.url && r.drm == null && item.localConfiguration?.mimeType == androidx.media3.common.MimeTypes.APPLICATION_M3U8) {
                androidx.media3.exoplayer.hls.HlsMediaSource.Factory(dataSource).setAllowChunklessPreparation(false)
                    .setExtractorFactory(HlsIgnoringPlaylistCodecs).createMediaSource(item)
            } else factory.createMediaSource(item)
        } catch (e: IllegalStateException) {
            val kind = android.net.Uri.parse(r.url).scheme ?: "?"
            app.tiviate.data.EventLog.problem("Player", "No player for $kind links: ${e.cause?.message ?: e.message}")
            showIssue(PlaybackIssue.UNSUPPORTED_FORMAT, "$kind://")
            return
        }
        if (place != null) player.setMediaSource(source, place) else player.setMediaSource(source, /* resetPosition = */ true)
        player.prepare()
        if (pausedAtMs == null) player.play() else player.pause()
    }

    /** Live (not a film or an archive), a web link with no DRM or DASH, and not already found unbufferable. */
    private fun bufferable(r: Request): Boolean = settings.liveRewind && !isFilm() && r.drm == null && !bufferBlocked(r.url) &&
        r.manifestMime != androidx.media3.common.MimeTypes.APPLICATION_MPD && (r.url.startsWith("http://") || r.url.startsWith("https://")) &&
        !r.url.substringBefore('?').endsWith(".mpd") && UdpProxy.rewrite(r.url, settings.udpProxy) == r.url

    private fun startBuffer(r: Request) {
        val window = (if (settings.hdProfile) settings.liveRewindMinutes.coerceAtMost(15) else settings.liveRewindMinutes) * 60_000L
        val buffer = liveBuffer?.takeIf { it.windowMs == window } ?: LiveBuffer(java.io.File(context.cacheDir, "live"), http, window).also { liveBuffer?.clear(); liveBuffer = it }
        bufferedLink = r.url
        bufferedLocal = null
        bufferScope.launch {
            val local = buffer.start(r.url, r.userAgent, r.headers)
            if (request?.url != r.url) return@launch // another channel meanwhile
            if (local == null) {
                noBuffer[r.url] = buffer.lastFailure to SystemClock.elapsedRealtime()
                app.tiviate.data.EventLog.note("Player", "Live rewind not available: ${buffer.lastFailure ?: "unknown"}")
            } else bufferedLocal = local
            startCurrent()
        }
    }

    /** The box's own sound decoder failed: FFmpeg's from now on, for this run of the app (GitHub #88). */
    private var softwareAudio = false

    private fun handleError(error: PlaybackException) {
        val r = request ?: return
        when {
            audioDecoderFailed(error) && !softwareAudio && !settings.preferSoftwareAudio -> {
                // GitHub #88 (Fire TV Stick 4K Max): MPEG Layer 2 sound that the box's decoder can't take. The same
                // channel again with the software decoder, as "Prefer software audio decoder" would.
                softwareAudio = true
                app.tiviate.data.EventLog.note("Player", "Sound decoder failed (${(error as androidx.media3.exoplayer.ExoPlaybackException).rendererFormat?.sampleMimeType}): software audio from now on")
                player.removeListener(listener)
                player.release()
                player = buildPlayer(settings)
                applyPreferences(settings)
                boundView?.player = player
                startCurrent(keepPlace = true)
                return
            }
            error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> {
                player.seekToDefaultPosition()
                player.prepare()
                return
            }
            // Raima (TOX3, report #166): the HLS playlist describes other tracks than the stream carries, so the player
            // can't match them. Read the stream itself (as for a playlist that lists no sound), before any other link
            // form: the .ts form of these links is refused (403), which then blamed the provider.
            hlsTracksMismatch(error) && hlsReadStream != r.url && r.drm == null &&
                player.currentMediaItem?.localConfiguration?.mimeType == MimeTypes.APPLICATION_M3U8 -> {
                hlsReadStream = r.url
                app.tiviate.data.EventLog.note("Player", "The playlist's tracks don't match the stream: reading the stream itself")
                startCurrent(keepPlace = true)
                return
            }
            error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED && r.forcedMime == null && !r.played -> {
                // URL without an extension that is actually HLS: retry once as HLS.
                request = r.copy(forcedMime = MimeTypes.APPLICATION_M3U8)
                startCurrent()
                return
            }
        }
        val status = httpStatus(error)
        val issue = PlaybackIssue.classify(status, error.errorCode)
        // The server doesn't know this link: the next form of it.
        val next = r.alternatives.firstOrNull()
        if (next != null && !r.played && StreamFallback.nextFormWorthTrying(issue)) {
            app.tiviate.data.EventLog.note("Player", "${app.tiviate.data.Logs.archiveForm(r.url)} failed (${status?.let { "HTTP $it" } ?: error.errorCodeName}); next: ${app.tiviate.data.Logs.archiveForm(next)}")
            request = r.copy(url = next, originalUrl = next, forcedMime = null, alternatives = r.alternatives.drop(1))
            startCurrent()
            return
        }
        // A catch-up link is built from the playlist's own catchup template: swapping the extension
        // produces a URL the provider never promised. On Huawei UWP archives the .ts form of a playseek
        // link 404s unconditionally, so when such a link hiccuped mid-playback the swap abandoned the
        // working stream for a dead one and the reconnect loop kept hitting 404.
        val other = if (r.url.contains("playseek=", ignoreCase = true)) null else StreamFallback.otherFormat(r.url)
        if (other != null && !r.played && StreamFallback.worthTrying(issue, r.triedOtherFormat)) {
            // Logged here too: a report showed only the other form's failure, never why the channel's own link failed.
            app.tiviate.data.EventLog.note("Player", "${app.tiviate.data.Logs.archiveForm(r.url)} failed (${status?.let { "HTTP $it" } ?: error.errorCodeName}); trying ${app.tiviate.data.Logs.archiveForm(other)}")
            request = r.copy(url = other, forcedMime = null, triedOtherFormat = true)
            workingUrl[r.channelKey] = other // kept only if it plays (cleared below on a second failure)
            startCurrent()
            return
        }
        if (r.triedOtherFormat && !r.played) {
            // The other format failed too: reconnect attempts (and "Try again") use the channel's own link.
            workingUrl.remove(r.channelKey)
            request = r.copy(url = r.originalUrl, forcedMime = null)
        }
        // The deepest cause says where it failed ("Failed to connect to host:port"): a report alone showed no more than the code.
        val cause = generateSequence(error.cause) { it.cause }.lastOrNull()?.let { " — " + app.tiviate.data.Logs.clean(it.message ?: it.javaClass.simpleName) }.orEmpty()
        val what = "${app.tiviate.data.Logs.archiveForm(r.url)}: ${status?.let { "HTTP $it" } ?: error.errorCodeName} (${issue.name}), played=${r.played}$cause"
        // A stream Tiviate can't decode is Tiviate's to fix; dead channels and busy accounts are the provider's.
        if (issue == PlaybackIssue.UNSUPPORTED_FORMAT) app.tiviate.data.EventLog.problem("Player", what) else app.tiviate.data.EventLog.note("Player", what)
        reconnector.onIssue(issue, status?.let { "HTTP $it" } ?: error.errorCodeName, played = r.played)
    }

    override fun togglePause() {
        if (request == null) return
        val paused = pausedAtMs
        if (paused == null) {
            player.pause()
            pausedAtMs = SystemClock.elapsedRealtime()
            _state.update { it.copy(isPaused = true) }
        } else {
            pausedAtMs = null
            _state.update { it.copy(isPaused = false) }
            when {
                isFilm() -> player.play() // a paused film carries on from the same place
                // Long pauses on live streams: rejoin the live edge with a fresh connection.
                SystemClock.elapsedRealtime() - paused > LIVE_REJOIN_MS -> startCurrent()
                else -> player.play()
            }
        }
    }

    /** A resync changed the playing channel's link (e.g. a rotated token): later reconnects use it. */
    fun updateUrl(channelKey: String, url: String) {
        val r = request ?: return
        if (r.channelKey != channelKey || r.originalUrl == url) return
        // Playing on the other format: follow the new link in that same format.
        val onFallback = r.url != r.originalUrl
        request = r.copy(url = if (onFallback) StreamFallback.otherFormat(url) ?: url else url, originalUrl = url, forcedMime = null)
    }

    /** Leaves a pause and rejoins the live edge with a fresh connection. */
    fun goLive() {
        if (request == null) return
        pausedAtMs = null
        _state.update { it.copy(isPaused = false) }
        startCurrent()
    }

    override fun retryNow() {
        // "Try again" starts over from the best known link, with format guessing allowed again.
        request = request?.let { r ->
            r.copy(url = workingUrl[r.channelKey] ?: r.originalUrl, forcedMime = null, triedOtherFormat = false, played = false)
        }
        reconnector.reset()
        _state.update { it.copy(error = null, issue = null, issueDetail = null, isBuffering = true) }
        startCurrent(keepPlace = true)
    }

    /**
     * The archived programme playing (start, stop), or null for live TV. Some providers hand catch-up as a
     * list the player reads as live — the duration it reports then covers the last few segments — so the
     * programme's own span is what the bar measures against.
     */
    @Volatile var archiveSpan: Pair<Long, Long>? = null

    /** How far into [archiveSpan] the archive link playing starts (TV-05c: opened again further in after a seek). */
    @Volatile var archiveOffsetMs: Long = 0L

    /** TV-05c: asked to open the archived programme again from this far in, when its stream can't seek itself. */
    var onArchiveSeek: ((Long) -> Unit)? = null
    /** Where a seek in such an archive is going, until it has been opened there. */
    @Volatile private var pendingArchiveMs: Long? = null
    private var scrubbingOn = false
    private val archiveSeekRunnable = Runnable {
        val to = pendingArchiveMs ?: return@Runnable
        if (scrubbingOn) return@Runnable
        pendingArchiveMs = null
        onArchiveSeek?.invoke(to)
    }
    /** The archive stream can seek by itself (an archive list or a file with a length). */
    private fun archiveSeekable(): Boolean = player.isCurrentMediaItemSeekable && player.duration != C.TIME_UNSET && player.duration > 0

    /** The channel's live link while an archive plays: an archive form that is this link plus a query can be ignored. */
    @Volatile var archiveLive: String? = null

    /** The server answered every archive link with live TV (GitHub #31): the caller plays the channel live and says so. */
    var onArchiveIgnored: (() -> Unit)? = null

    /**
     * Once an archive link's window is known (its timeline arrived): did the server ignore the archive query? Then the
     * next form, or the caller takes over. Checked once per link: a growing list (EDEM) changes its window all the time.
     */
    private fun checkArchiveWindow(timeline: androidx.media3.common.Timeline) {
        val r = request ?: return
        val span = archiveSpan ?: return
        if (r.archiveChecked || timeline.isEmpty) return
        val window = timeline.getWindow(player.currentMediaItemIndex.coerceIn(0, timeline.windowCount - 1), androidx.media3.common.Timeline.Window())
        if (window.durationMs == C.TIME_UNSET || window.durationMs <= 0) return // not known yet: the next update
        request = r.copy(archiveChecked = true)
        if (!archiveIgnored(r.url, archiveLive, window.isLive, window.durationMs, span.first, span.second, System.currentTimeMillis())) return
        val next = r.alternatives.firstOrNull()
        app.tiviate.data.EventLog.note("Player", "${app.tiviate.data.Logs.archiveForm(r.url)}: the server sent live TV, not the archive" + (next?.let { "; next: ${app.tiviate.data.Logs.archiveForm(it)}" } ?: ""))
        if (next != null) {
            request = r.copy(url = next, originalUrl = next, forcedMime = null, alternatives = r.alternatives.drop(1))
            startCurrent()
        } else {
            onArchiveIgnored?.invoke()
        }
    }

    /** Why the live channel playing can't be rewound right now (null: it can, or it isn't a live channel). */
    fun rewindBlocker(): String? {
        val r = request ?: return null
        if (archiveSpan != null || isFilm() || seekInfo() != null) return null
        if (!settings.liveRewind) return app.tiviate.ui.t("Rewinding is off (Settings › Playback).")
        return when {
            r.drm != null -> app.tiviate.ui.t("This channel is protected (DRM): it can't be rewound.")
            r.manifestMime == androidx.media3.common.MimeTypes.APPLICATION_MPD || r.url.substringBefore('?').endsWith(".mpd") -> app.tiviate.ui.t("This channel is a DASH stream: it can't be rewound.")
            !(r.url.startsWith("http://") || r.url.startsWith("https://")) || UdpProxy.rewrite(r.url, settings.udpProxy) != r.url -> app.tiviate.ui.t("This kind of stream can't be rewound.")
            bufferBlocked(r.url) -> when (noBuffer[r.url]?.first) {
                LiveBuffer.Failure.SPACE -> app.tiviate.ui.t("Not enough free storage for rewinding (300 MB needed). Free up space on this device.")
                LiveBuffer.Failure.CONTENT -> app.tiviate.ui.t("This channel's stream can't be recorded for rewinding (encrypted or with separate sound).")
                else -> app.tiviate.ui.t("The channel's stream didn't start in time for rewinding. It is tried again in 10 minutes.")
            }
            bufferedLink == r.url && bufferedLocal == null -> app.tiviate.ui.t("Rewinding is getting ready: try again in a few seconds.")
            else -> app.tiviate.ui.t("Too little recorded yet: try again in a few seconds.")
        }
    }

    override fun seekInfo(): SeekInfo? {
        val p = player
        // An archive knows its own span before the player has parsed anything: the bar is there from the
        // first moment of the stretch, so it does not blink away between one stretch and the next.
        archiveSpan?.let { span ->
            val total = (span.second - span.first).coerceAtLeast(1L)
            val at = pendingArchiveMs ?: (archiveOffsetMs + if (archiveSeekable()) p.currentPosition else p.contentPosition.coerceAtLeast(0))
            return SeekInfo(at.coerceIn(0, total), total, live = false)
        }
        if (request == null || !p.isCurrentMediaItemSeekable) return null
        val duration = p.duration
        if (duration == C.TIME_UNSET || duration <= 0) return null
        val live = p.isCurrentMediaItemLive
        // A live list's last few segments aren't worth a bar; Tiviate's own buffer (Rewind live TV) has one from the start.
        val ownBuffer = bufferedLocal != null && bufferedLink == request?.url
        if (live && duration < MIN_REWIND_MS && !ownBuffer) return null
        return SeekInfo(p.currentPosition.coerceIn(0, duration), duration, live)
    }

    override fun seekTo(positionMs: Long) {
        val info = seekInfo() ?: return
        beforeSeek = frameSerial
        val target = positionMs.coerceIn(0, info.durationMs)
        if (archiveSpan != null) app.tiviate.data.EventLog.note("Player", "Archive seek ${info.positionMs / 1000}s → ${target / 1000}s of ${info.durationMs / 1000}s")
        if (archiveSpan != null && !archiveSeekable()) {
            // TV-05c: the stream can't seek: the programme is opened again from there, once the viewer stops moving.
            val playing = archiveOffsetMs + player.contentPosition.coerceAtLeast(0)
            if (kotlin.math.abs(target - playing) < 1_500) {
                // Back where it already plays (a cancelled scrub): nothing to open.
                pendingArchiveMs = null
                main.removeCallbacks(archiveSeekRunnable)
                return
            }
            pendingArchiveMs = target
            main.removeCallbacks(archiveSeekRunnable)
            if (!scrubbingOn) main.postDelayed(archiveSeekRunnable, ARCHIVE_SEEK_SETTLE_MS)
            return
        }
        // Within an archive link that starts further in: the player's own position counts from that start.
        if (archiveSpan != null && archiveOffsetMs > 0) { player.seekTo((target - archiveOffsetMs).coerceAtLeast(0)); return }
        // Forward into the live end of a rewind window: back to the live edge (going back always goes back, even in a short window).
        if (info.live && target >= info.durationMs - LIVE_EDGE_MS && target > info.positionMs) player.seekToDefaultPosition() else player.seekTo(target)
    }

    override fun seekBy(deltaMs: Long) {
        seekInfo()?.let { seekTo(it.positionMs + deltaMs) }
    }

    override fun setScrubbing(on: Boolean) {
        val was = scrubbingOn
        scrubbingOn = on
        if (was && !on && pendingArchiveMs != null) { main.removeCallbacks(archiveSeekRunnable); main.post(archiveSeekRunnable) }
        runCatching { if (player.isScrubbingModeEnabled != on) player.setScrubbingModeEnabled(on) }
    }

    override fun setSpeed(speed: Float) = player.setPlaybackSpeed(speed)

    override val speed: Float get() = player.playbackParameters.speed

    override fun stop() {
        // Callers may arrive from a background coroutine (e.g. after a playlist sync): the player only runs on its own thread.
        if (Looper.myLooper() != player.applicationLooper) { main.post { stop() }; return }
        main.removeCallbacks(retryRunnable)
        pendingAudioMs = null
        request = null
        pausedAtMs = null
        handingOver = false
        player.stop()
        player.clearMediaItems()
        _state.value = PlaybackState()
        liveBuffer?.clear()
        bufferedLink = null
    }

    override fun release() {
        main.removeCallbacksAndMessages(null)
        liveBuffer?.clear()
        player.removeListener(listener)
        player.release()
    }

    override fun audioTracks(): List<TrackOption> = options(C.TRACK_TYPE_AUDIO)
    override fun textTracks(): List<TrackOption> = options(C.TRACK_TYPE_TEXT)
    override fun videoTracks(): List<TrackOption> = options(C.TRACK_TYPE_VIDEO)

    override fun selectVideo(option: TrackOption?) {
        val builder = player.trackSelectionParameters.buildUpon()
        if (option == null) {
            builder.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        } else {
            val group = player.currentTracks.groups.getOrNull(option.groupIndex) ?: return
            builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex.takeIf { it < group.length } ?: return))
        }
        player.trackSelectionParameters = builder.build()
        restartIfTunneled()
    }

    /** True unless the viewer picked a fixed quality for this channel. */
    fun isAutoQuality(): Boolean = player.trackSelectionParameters.overrides.values.none { it.type == C.TRACK_TYPE_VIDEO }

    override fun stats(): PlaybackStats {
        val v = player.videoFormat
        val a = player.audioFormat
        return PlaybackStats(
            videoCodec = v?.let { codecName(it) },
            width = v?.width?.takeIf { it > 0 } ?: 0,
            height = v?.height?.takeIf { it > 0 } ?: 0,
            frameRate = v?.frameRate?.takeIf { it > 0 } ?: _state.value.frameRate,
            videoBitrate = v?.bitrate?.takeIf { it > 0 },
            audioCodec = a?.let { codecName(it) },
            audioChannels = a?.channelCount?.takeIf { it > 0 } ?: 0,
            sampleRate = a?.sampleRate?.takeIf { it > 0 } ?: 0,
            bufferedMs = player.totalBufferedDuration,
            droppedFrames = player.videoDecoderCounters?.droppedBufferCount ?: 0,
            bandwidthKbps = androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.getSingletonInstance(context).bitrateEstimate / 1000,
        )
    }

    private fun codecName(f: Format): String =
        (f.codecs?.substringBefore('.')?.takeIf { it.isNotBlank() } ?: f.sampleMimeType?.substringAfter('/') ?: "?").uppercase(Locale.ROOT)

    override fun selectAudio(option: TrackOption) {
        val group = player.currentTracks.groups.getOrNull(option.groupIndex) ?: return
        app.tiviate.data.EventLog.note("Player", "Audio picked: ${option.label}")
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex.takeIf { it < group.length } ?: return))
            .build()
        restartIfTunneled()
    }

    /**
     * Tunneled playback can't swap one track in place on many TV chips: playback broke until the channel was changed
     * (Reddit). The stream restarts where it was, keeping the track just chosen (a channel change is what clears it).
     */
    private fun restartIfTunneled() {
        if (settings.tunneling && !settings.videoTextureView && request != null) main.post { startCurrent(keepPlace = true) }
    }

    override fun selectText(option: TrackOption?) {
        val builder = player.trackSelectionParameters.buildUpon()
        if (option == null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            val group = player.currentTracks.groups.getOrNull(option.groupIndex) ?: return
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex.takeIf { it < group.length } ?: return))
        }
        player.trackSelectionParameters = builder.build()
    }

    override fun bindView(view: PlayerView) {
        boundView = view
        view.player = player
    }

    private fun options(type: Int): List<TrackOption> {
        val out = ArrayList<TrackOption>()
        player.currentTracks.groups.forEachIndexed { gi, group ->
            if (group.type != type) return@forEachIndexed
            for (ti in 0 until group.length) {
                if (!group.isTrackSupported(ti)) continue
                val f = group.getTrackFormat(ti)
                val name = f.label ?: if (isClosedCaptions(f)) "CC" else f.language?.let { Locale.forLanguageTag(it).displayLanguage.takeIf(String::isNotBlank) } ?: "Track ${out.size + 1}"
                val label = when (type) {
                    C.TRACK_TYPE_AUDIO -> listOfNotNull(name, audioBadge(f)).joinToString(" · ")
                    C.TRACK_TYPE_VIDEO -> listOfNotNull(
                        "${f.width} × ${f.height}".takeIf { f.width > 0 && f.height > 0 },
                        f.bitrate.takeIf { it > 0 }?.let { "%.1f Mbps".format(Locale.ROOT, it / 1_000_000f) },
                    ).joinToString(" · ").ifBlank { "Track ${out.size + 1}" }
                    else -> name
                }
                out += TrackOption(gi, ti, label, group.isTrackSelected(ti), f.language)
            }
        }
        return out
    }

    private fun Tracks.selectedFormat(type: Int): Format? {
        for (group in groups) {
            if (group.type != type) continue
            for (i in 0 until group.length) if (group.isTrackSelected(i)) return group.getTrackFormat(i)
        }
        return null
    }

    private fun httpStatus(error: PlaybackException): Int? {
        var t: Throwable? = error
        while (t != null) {
            if (t is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) return t.responseCode
            t = t.cause
        }
        return null
    }

    companion object {
        private const val LIVE_REJOIN_MS = 30_000L
        /** Live channels get a seek bar only when the provider keeps at least this much to rewind. */
        private const val MIN_REWIND_MS = 2 * 60_000L
        private const val LIVE_EDGE_MS = 10_000L
        /** TV-05c: a link too slow for the buffer is tried again after this long. */
        private const val BUFFER_RETRY_MS = 10 * 60_000L
        /** TV-05c: an archive that can't seek is opened again this long after the last skip key. */
        private const val ARCHIVE_SEEK_SETTLE_MS = 800L
        private const val BUSY_NOTICE = "Your account is busy on another device — waiting for it to free up…"

        private val EXTRACTORS = DefaultExtractorsFactory()
            .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS)
            .setConstantBitrateSeekingEnabled(true)
            // Closed captions ride inside the video, and IPTV streams seldom announce them: offer them anyway, as
            // ExoPlayer once did (Reddit, 5 Dec 2026). A channel without any shows nothing when they are chosen.
            .setTsSubtitleFormats(listOf(Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_CEA608).build()))

        private val SOFTWARE_FIRST = MediaCodecSelector { mimeType, secure, tunneling ->
            MediaCodecUtil.getDecoderInfos(mimeType, secure, tunneling).sortedBy { it.hardwareAccelerated }
        }

        fun audioBadge(f: Format): String? = listOfNotNull(audioCodec(f), audioChannels(f)).joinToString(" ").ifEmpty { null }

        fun audioCodec(f: Format): String? = when (f.sampleMimeType) {
            MimeTypes.AUDIO_AAC -> "AAC"
            MimeTypes.AUDIO_AC3 -> "Dolby Digital"
            MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "Dolby Digital+"
            MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD -> "DTS"
            MimeTypes.AUDIO_MPEG -> "MP3"
            MimeTypes.AUDIO_MPEG_L2 -> "MP2"
            MimeTypes.AUDIO_OPUS -> "Opus"
            else -> null
        }

        fun audioChannels(f: Format): String? = when (f.channelCount) {
            1 -> "Mono"; 2 -> "Stereo"; 6 -> "5.1"; 8 -> "7.1"; Format.NO_VALUE -> null; else -> "${f.channelCount}ch"
        }
    }
}

/**
 * Audio sync: the picture follows the audio clock, so reporting the clock [offsetUs] ahead shows
 * pictures sooner, which makes the sound come later. Unknown positions pass through.
 */
/** The HLS playlist named tracks the stream doesn't carry (report #166): Media3 can't bind them. */
internal fun hlsTracksMismatch(error: PlaybackException): Boolean =
    generateSequence<Throwable>(error) { it.cause }.any { it.message?.contains("Unable to bind a sample queue to TrackGroup") == true }

/** A decoder of the sound (not the picture) failed to start or to decode (GitHub #88). */
internal fun audioDecoderFailed(error: PlaybackException): Boolean =
    error is androidx.media3.exoplayer.ExoPlaybackException && error.type == androidx.media3.exoplayer.ExoPlaybackException.TYPE_RENDERER &&
        error.rendererFormat?.sampleMimeType?.let(MimeTypes::isAudio) == true

internal fun shiftAudioClock(positionUs: Long, offsetUs: Long): Long =
    if (positionUs == AudioSink.CURRENT_POSITION_NOT_SET) positionUs else (positionUs + offsetUs).coerceAtLeast(0)

private fun isEnglish(language: String?) = language?.lowercase()?.let { it == "en" || it == "eng" || it.startsWith("en-") } == true

/** Subtitles on by default? Only for English sound, when the setting is on and "for all channels" is not deciding. */
/**
 * A server that ignores an archive's query (?utc=, playseek=) answers with its live window, so what plays is "now", not the
 * programme (GitHub #31, Markíza). Only the live link plus a query is judged: dedicated archive paths (timeshift_abs,
 * /timeshift/) can look live and are real archives. A growing list from the programme's start (EDEM) is long enough; a
 * sealed playseek answer comes as a "recording", then a fraction of the programme's length gives it away.
 */
internal fun archiveIgnored(
    formUrl: String, liveUrl: String?, isLive: Boolean, windowMs: Long, programmeStartMs: Long, programmeEndMs: Long, nowMs: Long,
): Boolean {
    if (liveUrl == null || formUrl == liveUrl || formUrl.substringBefore('?') != liveUrl.substringBefore('?')) return false
    val age = nowMs - programmeStartMs
    if (age < 10 * 60_000 || windowMs <= 0) return false
    if (isLive) return windowMs < age / 2
    // A recording much shorter than the programme: live TV only when Tiviate sealed the list (a playseek link,
    // SealCatchupInterceptor); any other short recording is a short archive and plays.
    val sealed = formUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true) && Regex("""[?&]playseek=""").containsMatchIn(formUrl)
    return sealed && windowMs < (programmeEndMs - programmeStartMs) / 4
}

/**
 * One log line on a channel's tracks: "*" on the ones playing, "(can't play)" on those this device can't decode. A report
 * then shows why a channel is silent or keeps one language (TOX3 reports, 5-6 Dec 2026).
 */
internal fun describeTracks(tracks: Tracks): String {
    fun of(type: Int): List<String> = tracks.groups.filter { it.type == type }.flatMap { g ->
        (0 until g.length).map { i ->
            val f = g.getTrackFormat(i)
            val mime = f.sampleMimeType?.substringAfter('/')?.uppercase(Locale.ROOT) ?: "?"
            val about = when (type) {
                C.TRACK_TYPE_VIDEO -> listOfNotNull(mime, "${f.width}×${f.height}".takeIf { f.width > 0 && f.height > 0 })
                C.TRACK_TYPE_AUDIO -> listOfNotNull(Media3Engine.audioCodec(f) ?: mime, Media3Engine.audioChannels(f), f.language)
                else -> listOf(f.language ?: mime)
            }
            (about + listOfNotNull("*".takeIf { g.isTrackSelected(i) }, "(can't play)".takeIf { !g.isTrackSupported(i) })).joinToString(" ")
        }
    }
    val subtitles = of(C.TRACK_TYPE_TEXT)
    return listOfNotNull(
        "video " + of(C.TRACK_TYPE_VIDEO).joinToString(", ").ifEmpty { "none" },
        "audio " + of(C.TRACK_TYPE_AUDIO).joinToString(", ").ifEmpty { "none" },
        subtitles.takeIf { it.isNotEmpty() }?.let { "subtitles " + it.joinToString(", ") },
    ).joinToString("; ")
}

internal fun autoSubtitles(audioLanguage: String?, enabled: Boolean, forAll: Boolean): Boolean =
    enabled && !forAll && isEnglish(audioLanguage)

internal fun isClosedCaptions(f: Format): Boolean =
    listOf(f.sampleMimeType, f.codecs).any { it == MimeTypes.APPLICATION_CEA608 || it == MimeTypes.APPLICATION_CEA708 }

/** Which subtitle track: English first, then one without a language; none otherwise. */
internal fun pickSubtitle(languages: List<String?>): Int? =
    languages.indexOfFirst(::isEnglish).takeIf { it >= 0 } ?: languages.indexOfFirst { it == null || it == "und" }.takeIf { it >= 0 }

/**
 * Media3 reads an HLS segment for only the codecs its playlist names: AAC sound in a playlist that names only the video is
 * left out (Raima's TOX3, reports #152 #153). For the second try on such a link, the segments are read for what they hold.
 */
private object HlsIgnoringPlaylistCodecs : androidx.media3.exoplayer.hls.HlsExtractorFactory by androidx.media3.exoplayer.hls.HlsExtractorFactory.DEFAULT {
    override fun createExtractor(
        uri: android.net.Uri, format: androidx.media3.common.Format, muxedCaptionFormats: List<androidx.media3.common.Format>?,
        timestampAdjuster: androidx.media3.common.util.TimestampAdjuster, responseHeaders: Map<String, List<String>>,
        sniffingExtractorInput: androidx.media3.extractor.ExtractorInput, playerId: androidx.media3.exoplayer.analytics.PlayerId,
    ) = androidx.media3.exoplayer.hls.HlsExtractorFactory.DEFAULT.createExtractor(
        uri, format.buildUpon().setCodecs(null).build(), muxedCaptionFormats, timestampAdjuster, responseHeaders, sniffingExtractorInput, playerId,
    )
}
