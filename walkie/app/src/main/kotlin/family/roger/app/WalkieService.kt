package family.roger.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import family.roger.core.ChannelKey
import family.roger.core.FRAME_SAMPLES
import family.roger.core.Peer
import family.roger.core.PictureCode
import family.roger.core.Radio
import family.roger.core.RadioListener
import family.roger.core.Sounds
import family.roger.core.TalkStart
import family.roger.core.Transport
import family.roger.core.Voice
import family.roger.core.VoiceFx
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Lets the radio live on while the socket under it is replaced. */
private class SwitchingTransport : Transport {
    @Volatile var target: UdpTransport? = null

    override fun send(data: ByteArray, to: InetSocketAddress) {
        target?.send(data, to)
    }

    override fun broadcast(data: ByteArray) {
        target?.broadcast(data)
    }
}

/**
 * Owns the radio, sockets and audio. State is only touched on the main thread;
 * other threads post to [main].
 */
class WalkieService : Service(), Controls {
    inner class LocalBinder : Binder() {
        val controls: Controls get() = this@WalkieService
    }

    private val main = Handler(Looper.getMainLooper())
    private val prefs by lazy { Prefs(this) }
    private val transport = SwitchingTransport()
    private val mic = AudioIn()
    private var out: AudioOut? = null
    @Volatile private var radio: Radio? = null

    private var running = false
    private var generation = 0
    private var ticker: ScheduledExecutorService? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var network: Network? = null
    private var link: LinkInfo? = null

    private var talking = false
    private var listening = false
    private var peers = emptyList<Peer>()
    private var speaker: Int? = null
    private var lastSound: Int? = null
    @Volatile private var level = 0f

    private var observer: ((UiState) -> Unit)? = null
    private var published: UiState? = null
    private val publishPending = AtomicBoolean()

    private val finishTalk = Runnable { endTalk() }
    private val forgetSound = Runnable {
        lastSound = null
        publish()
    }

    override fun onBind(intent: Intent?): IBinder = LocalBinder()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_OFF) {
            turnOff()
            return START_NOT_STICKY
        }
        // Android demands this soon after startForegroundService, even if we stop right away.
        if (!goForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        val code = prefs.code?.let(PictureCode::decode)
        if (code == null || !prefs.radioOn) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        startRadio(code)
        return START_STICKY
    }

    override fun onDestroy() {
        stopRadio()
        super.onDestroy()
    }

    private fun goForeground(): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(NOTIFICATION, notification())
        }
        true
    } catch (e: RuntimeException) {
        // Android may refuse a restart from the background. Opening the app starts us again.
        Log.w(TAG, "not allowed to run in the foreground", e)
        false
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val off = PendingIntent.getService(
            this, 1, Intent(this, WalkieService::class.java).setAction(ACTION_OFF), PendingIntent.FLAG_IMMUTABLE,
        )
        val icon = Icon.createWithResource(this, R.drawable.ic_stat)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(icon)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(icon, getString(R.string.notification_off), off).build())
            .build()
    }

    // The wake lock is held for as long as the radio is on: that is the point of a walkie talkie.
    @SuppressLint("WakelockTimeout")
    private fun startRadio(code: List<Int>) {
        if (running) return
        running = true
        val wifi = applicationContext.getSystemService(WifiManager::class.java)
        @Suppress("DEPRECATION")
        wifiLock = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, TAG).apply { acquire() }
        multicastLock = wifi.createMulticastLock(TAG).apply { acquire() }
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "roger:radio")
            .apply { acquire() }
        out = AudioOut(this, { Sounds.pcm(Sounds.ROGER) }) { setLevel(it) }
        watchWifi()
        startTicker()
        createRadio(code)
        publish()
    }

    private fun stopRadio() {
        if (!running) return
        running = false
        closeRadio()
        ticker?.shutdown()
        ticker = null
        networkCallback?.let { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) }
        networkCallback = null
        closeTransport()
        out?.close()
        out = null
        wifiLock?.release()
        multicastLock?.release()
        wakeLock?.release()
        main.removeCallbacks(forgetSound)
        lastSound = null
        level = 0f
    }

    private fun startTicker() {
        var ticks = 0
        ticker = Executors.newSingleThreadScheduledExecutor().also {
            it.scheduleWithFixedDelay({
                try {
                    radio?.let { current ->
                        current.tick()
                        if (current.peers.isEmpty() && ++ticks % SWEEP_TICKS == FIRST_SWEEP_TICK) transport.target?.sweep()
                    }
                    main.post(::refresh)
                } catch (e: RuntimeException) {
                    // An escaped exception would silently cancel the ticker.
                    Log.e(TAG, "tick failed", e)
                }
            }, TICK_MILLIS, TICK_MILLIS, TimeUnit.MILLISECONDS)
        }
    }

    private fun refresh() {
        val current = radio ?: return
        peers = current.peers.toList()
        if (listening && !current.isReceiving) listening = false
        publish()
    }

    /** Deriving the key is slow on purpose, so the first time runs on its own thread. */
    private fun createRadio(code: List<Int>) {
        val wanted = ++generation
        val cached = prefs.key
        if (cached != null) {
            attachRadio(ChannelKey.fromBytes(cached))
            return
        }
        Thread({
            val key = ChannelKey.derive(code)
            main.post {
                if (wanted == generation && running) {
                    prefs.key = key.raw
                    attachRadio(key)
                }
            }
        }, "derive-key").start()
    }

    private fun attachRadio(key: ChannelKey) {
        lateinit var created: Radio
        val listener = object : RadioListener {
            override fun onPeersChanged(peers: List<Peer>) = whileCurrent { this@WalkieService.peers = peers.toList() }

            override fun onIncomingTalk(from: Peer) = whileCurrent { hear(created, from) }

            override fun onIncomingSound(from: Peer, sound: Int) = whileCurrent {
                if (sound in 0 until Sounds.SENDABLE) {
                    speaker = from.avatar
                    showSound(sound)
                }
            }

            override fun onTalkCut() = whileCurrent { cutTalk() }

            private fun whileCurrent(action: () -> Unit) {
                main.post {
                    if (radio === created) {
                        action()
                        publish()
                    }
                }
            }
        }
        created = Radio(prefs.deviceId, prefs.avatar, key, transport, listener, clock = { SystemClock.elapsedRealtime() })
        radio = created
        created.start()
    }

    private fun closeRadio() {
        generation++
        if (talking) endTalk()
        radio?.close()
        radio = null
        peers = emptyList()
        listening = false
        speaker = null
    }

    private fun watchWifi() {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(changed: Network, properties: LinkProperties) =
                useNetwork(changed, linkOf(properties))

            override fun onLost(lost: Network) {
                if (lost != network) return
                closeTransport()
                publish()
            }
        }
        // No INTERNET capability asked for: a router without internet is fine for us.
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        getSystemService(ConnectivityManager::class.java).registerNetworkCallback(request, callback, main)
        networkCallback = callback
    }

    private fun linkOf(properties: LinkProperties): LinkInfo? = properties.linkAddresses.firstNotNullOfOrNull {
        val address = it.address
        if (address is Inet4Address && !address.isLoopbackAddress) LinkInfo(address, it.prefixLength) else null
    }

    private fun useNetwork(next: Network, nextLink: LinkInfo?) {
        if (!running || (next == network && nextLink == link && transport.target != null)) return
        closeTransport()
        if (nextLink == null) return
        try {
            transport.target = UdpTransport(PORT, nextLink, next::bindSocket) { data, length, from ->
                radio?.onDatagram(data, length, from)
            }
        } catch (e: java.io.IOException) {
            Log.e(TAG, "could not open the socket", e)
            return
        }
        network = next
        link = nextLink
        radio?.networkChanged()
        publish()
    }

    private fun closeTransport() {
        transport.target?.close()
        transport.target = null
        network = null
        link = null
    }

    override fun talkDown(voice: Voice) {
        // Pressed again during the tail of the last talk: just carry on.
        main.removeCallbacks(finishTalk)
        if (talking) return
        val current = radio
        val allowed = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (current == null || transport.target == null || !allowed || current.startTalk() != TalkStart.OK) {
            bonk()
            return
        }
        talking = true
        listening = false
        vibrate()
        val chirp = Sounds.pcm(Sounds.TALK_ON)
        out?.play(chirp)
        val effect = VoiceFx(voice)
        mic.start(
            skipFrames = chirp.size / FRAME_SAMPLES + CHIRP_LATENCY_FRAMES,
            onFrame = { frame, loudness ->
                current.sendFrame(effect.process(frame))
                setLevel(loudness)
            },
            onError = {
                main.post {
                    if (talking) {
                        endTalk()
                        bonk()
                    }
                }
            },
        )
        publish()
    }

    override fun talkUp() {
        if (!talking) return
        main.removeCallbacks(finishTalk)
        // People let go on the last syllable.
        main.postDelayed(finishTalk, TAIL_MILLIS)
    }

    private fun endTalk() {
        main.removeCallbacks(finishTalk)
        if (!talking) return
        mic.stop()
        radio?.endTalk()
        talking = false
        level = 0f
        publish()
    }

    private fun cutTalk() {
        if (!talking) return
        main.removeCallbacks(finishTalk)
        mic.stop()
        talking = false
        bonk()
    }

    private fun hear(source: Radio, from: Peer) {
        listening = true
        speaker = from.avatar
        vibrate()
        out?.playTalk {
            val frame = source.nextPlaybackFrame()
            if (frame == null) main.post {
                listening = false
                publish()
            }
            frame
        }
    }

    override fun sendSound(sound: Int) {
        if (!running) return
        radio?.sendSound(sound)
        speaker = null
        showSound(sound)
        publish()
    }

    private fun showSound(sound: Int) {
        out?.play(Sounds.pcm(sound))
        lastSound = sound
        main.removeCallbacks(forgetSound)
        main.postDelayed(forgetSound, SOUND_SHOWN_MILLIS)
    }

    private fun bonk() {
        out?.play(Sounds.pcm(Sounds.BONK))
    }

    private fun vibrate() {
        @Suppress("DEPRECATION")
        val vibrator = getSystemService(Vibrator::class.java)
        vibrator?.vibrate(VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    override fun setAvatar(avatar: Int) {
        prefs.avatar = avatar
        radio?.avatar = avatar
    }

    override fun setCode(code: String) {
        if (code == prefs.code) return
        val pictures = PictureCode.decode(code) ?: return
        prefs.code = code
        if (!running) return
        closeRadio()
        createRadio(pictures)
        publish()
    }

    override fun turnOff() {
        prefs.radioOn = false
        stopRadio()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        publish()
    }

    override fun observe(observer: ((UiState) -> Unit)?) {
        this.observer = observer
        published = null
        publish()
    }

    private fun setLevel(value: Float) {
        level = value
        if (publishPending.compareAndSet(false, true)) main.postDelayed({
            publishPending.set(false)
            publish()
        }, 33)
    }

    private fun publish() {
        val state = UiState(
            radioOn = prefs.radioOn,
            wifi = transport.target != null,
            peers = peers,
            phase = when {
                talking -> Phase.TALKING
                listening -> Phase.LISTENING
                peers.isEmpty() -> Phase.SEARCHING
                else -> Phase.READY
            },
            level = level,
            speakerAvatar = speaker.takeIf { listening || lastSound != null },
            lastSound = lastSound,
        )
        if (state == published) return
        published = state
        observer?.invoke(state)
    }

    companion object {
        const val ACTION_OFF = "family.roger.app.OFF"
        private const val TAG = "WalkieService"
        private const val CHANNEL = "walkie"
        private const val NOTIFICATION = 1
        private const val TICK_MILLIS = 250L
        private const val SWEEP_TICKS = 60
        /** Give broadcast 4 s to work before trying every address. */
        private const val FIRST_SWEEP_TICK = 16
        private const val TAIL_MILLIS = 150L
        private const val SOUND_SHOWN_MILLIS = 1500L
        /** Speaker delay after the chirp has been handed over. */
        private const val CHIRP_LATENCY_FRAMES = 2
    }
}
