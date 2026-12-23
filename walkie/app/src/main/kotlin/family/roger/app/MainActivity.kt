package family.roger.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import family.roger.core.PictureCode
import family.roger.core.Voice

enum class Screen { CHOOSE, SHOW_CODE, ENTER_CODE, AVATAR, PERMISSION, MIC, RADIO, SETTINGS }

class MainActivity : Activity(), RadioActions, SettingsActions {
    private val prefs by lazy { Prefs(this) }
    private lateinit var root: FrameLayout
    var screen = Screen.CHOOSE
        private set
    private var radioView: RadioView? = null
    private var state = UiState()
    private var started = false
    private var bound = false
    private val hold = TalkHold({ controls?.talkDown(prefs.voice) }, { controls?.talkUp() })

    /** The running service. Tests put a fake here. */
    var controls: Controls? = null
        set(value) {
            field?.observe(null)
            field = value
            value?.observe(::onState)
        }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            controls = (service as? WalkieService.LocalBinder)?.controls
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            controls = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        volumeControlStream = AudioManager.STREAM_MUSIC
        root = FrameLayout(this)
        root.setOnApplyWindowInsetsListener { view, insets ->
            padForBars(view, insets)
            insets
        }
        setContentView(root)
        state = UiState(radioOn = prefs.radioOn)
        show(if (prefs.setupDone && prefs.code != null) Screen.RADIO else Screen.CHOOSE)
    }

    override fun onStart() {
        super.onStart()
        started = true
        // It may have been turned off from the notification while we were away.
        if (!prefs.radioOn) onState(UiState(radioOn = false))
        connect()
    }

    override fun onResume() {
        super.onResume()
        // Back from the system settings page.
        if (screen == Screen.MIC && hasMic()) permissionsDone()
    }

    override fun onPause() {
        hold.releaseAll()
        super.onPause()
    }

    override fun onStop() {
        started = false
        controls = null
        if (bound) unbindService(connection)
        bound = false
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) hold.releaseAll()
    }

    /** Starts the walkie talkie, but only once setup is over and only while we are visible. */
    private fun connect() {
        val wanted = screen == Screen.RADIO || screen == Screen.SETTINGS
        if (!started || !wanted || !prefs.radioOn || prefs.code == null) return
        startForegroundService(Intent(this, WalkieService::class.java))
        if (!bound) {
            bound = bindService(Intent(this, WalkieService::class.java), connection, Context.BIND_AUTO_CREATE)
        }
    }

    private fun onState(next: UiState) {
        state = next
        radioView?.show(next)
    }

    fun show(next: Screen) {
        hold.releaseAll()
        screen = next
        val skin = prefs.skin.palette
        val screens = Screens(this, skin)
        radioView = null
        val view: View = when (next) {
            Screen.CHOOSE -> screens.choose(
                onMake = { show(Screen.SHOW_CODE) },
                onHave = { show(Screen.ENTER_CODE) },
                onBack = if (prefs.setupDone) ({ show(Screen.SETTINGS) }) else null,
            )
            Screen.SHOW_CODE -> {
                val code = PictureCode.random()
                screens.showCode(code, onDone = { saveCode(code) }, onBack = { show(Screen.CHOOSE) })
            }
            Screen.ENTER_CODE -> screens.enterCode(onFull = ::saveCode, onBack = { show(Screen.CHOOSE) })
            Screen.AVATAR -> screens.avatar(prefs.avatar, onPick = {
                prefs.avatar = it
                show(Screen.PERMISSION)
            }, onBack = { show(Screen.CHOOSE) })
            Screen.PERMISSION -> screens.permission(::askPermissions)
            Screen.MIC -> {
                val canAsk = shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
                screens.micDenied(canAsk, onFix = { if (canAsk) askPermissions() else openAppSettings() }, onBack = ::permissionsDone)
            }
            Screen.RADIO -> RadioView(this, skin, prefs.voice, this).also {
                radioView = it
                it.show(state)
            }
            Screen.SETTINGS -> settingsView(this, prefs, this)
        }
        dress(skin)
        root.removeAllViews()
        root.addView(view)
        connect()
    }

    private fun saveCode(code: List<Int>) {
        val encoded = PictureCode.encode(code)
        controls?.setCode(encoded) ?: run { prefs.code = encoded }
        show(if (prefs.setupDone) Screen.RADIO else Screen.AVATAR)
    }

    private fun hasMic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun askPermissions() {
        val wanted = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        requestPermissions(wanted.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        // An interrupted request reports nothing; leave the page as it is.
        if (permissions.isEmpty()) return
        if (hasMic()) permissionsDone() else show(Screen.MIC)
    }

    /** The radio works without the mic (it can still listen), so this never blocks. */
    private fun permissionsDone() {
        prefs.setupDone = true
        show(Screen.RADIO)
        askToIgnoreBatteryOnce()
    }

    // Family sideload only: a walkie talkie that sleeps is broken.
    @SuppressLint("BatteryLife")
    private fun askToIgnoreBatteryOnce() {
        val power = getSystemService(PowerManager::class.java)
        if (prefs.askedBattery || power.isIgnoringBatteryOptimizations(packageName)) return
        prefs.askedBattery = true
        open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
    }

    private fun openAppSettings() =
        open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: android.content.ActivityNotFoundException) {
            // Some cut-down Android builds lack these pages; nothing else to offer.
        }
    }

    @SuppressLint("GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when (screen) {
            Screen.SHOW_CODE, Screen.ENTER_CODE, Screen.AVATAR -> show(Screen.CHOOSE)
            Screen.SETTINGS -> show(Screen.RADIO)
            Screen.MIC -> permissionsDone()
            Screen.CHOOSE -> if (prefs.setupDone) show(Screen.SETTINGS) else finish()
            // A child mashing Back must not leave the walkie talkie.
            Screen.RADIO -> Unit
            Screen.PERMISSION -> finish()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val volume = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        if (!volume || screen != Screen.RADIO || !prefs.volumeKeysTalk || !state.radioOn) {
            return super.dispatchKeyEvent(event)
        }
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) talkDown(event.keyCode)
            KeyEvent.ACTION_UP -> hold.release(event.keyCode)
        }
        return true
    }

    private fun talkDown(holder: Int) {
        if (hasMic()) hold.press(holder) else show(Screen.MIC)
    }

    override fun talkDown() = talkDown(TalkHold.TOUCH)
    override fun talkUp() = hold.release(TalkHold.TOUCH)
    override fun sound(sound: Int) {
        controls?.sendSound(sound)
    }

    override fun voice(voice: Voice) {
        prefs.voice = voice
    }

    override fun openSettings() = show(Screen.SETTINGS)

    override fun turnOn() {
        prefs.radioOn = true
        onState(UiState())
        connect()
    }

    override fun skin(skin: Skin) {
        prefs.skin = skin
        show(Screen.SETTINGS)
    }

    override fun animal(avatar: Int) {
        controls?.setAvatar(avatar) ?: run { prefs.avatar = avatar }
    }

    override fun volumeKeysTalk(on: Boolean) {
        prefs.volumeKeysTalk = on
    }

    override fun newCode() {
        AlertDialog.Builder(this)
            .setMessage(R.string.new_code_confirm)
            .setPositiveButton(R.string.change) { _, _ -> show(Screen.CHOOSE) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    override fun lockToApp() {
        show(Screen.RADIO)
        startLockTask()
    }

    override fun radioOff() {
        controls?.turnOff() ?: run { prefs.radioOn = false }
        state = UiState(radioOn = false)
        show(Screen.RADIO)
    }

    override fun close() = show(Screen.RADIO)

    private fun padForBars(view: View, insets: WindowInsets) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
        } else {
            @Suppress("DEPRECATION")
            view.setPadding(
                insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                insets.systemWindowInsetRight, insets.systemWindowInsetBottom,
            )
        }
    }

    /** Colours the window and the system bars to match the skin. */
    @Suppress("DEPRECATION")
    private fun dress(palette: Palette) {
        window.setBackgroundDrawable(ColorDrawable(palette.background))
        window.statusBarColor = palette.background
        window.navigationBarColor = palette.background
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (palette.lightBars) light else 0, light)
        } else {
            val light = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            window.decorView.systemUiVisibility = if (palette.lightBars) light else 0
        }
    }
}
