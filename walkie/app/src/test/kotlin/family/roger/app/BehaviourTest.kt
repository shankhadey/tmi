package family.roger.app

import android.Manifest
import android.app.Application
import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import family.roger.core.Voice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

private class FakeControls : Controls {
    val calls = mutableListOf<String>()
    override fun talkDown(voice: Voice) { calls.add("down $voice") }
    override fun talkUp() { calls.add("up") }
    override fun sendSound(sound: Int) { calls.add("sound $sound") }
    override fun setAvatar(avatar: Int) { calls.add("avatar $avatar") }
    override fun setCode(code: String) { calls.add("code $code") }
    override fun turnOff() { calls.add("off") }
    override fun observe(observer: ((UiState) -> Unit)?) = Unit
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xhdpi")
class BehaviourTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val controls = FakeControls()

    @Before
    fun grantMic() = shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)

    private fun setUpPrefs() = Prefs(app).apply {
        code = "0-1-2-3-4-5"
        setupDone = true
        askedBattery = true
    }

    private fun radio(): MainActivity {
        setUpPrefs()
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        activity.controls = controls
        return activity
    }

    private fun MainActivity.content(): View = findViewById<ViewGroup>(android.R.id.content).getChildAt(0)

    private fun View.touch(action: Int) {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, action, width / 2f, height / 2f, 0)
        dispatchTouchEvent(event)
        event.recycle()
    }

    private fun MainActivity.volume(action: Int, repeat: Int = 0, code: Int = KeyEvent.KEYCODE_VOLUME_DOWN) =
        dispatchKeyEvent(KeyEvent(0, 0, action, code, repeat))

    @Test
    fun holdingTalkStartsAndReleasingStops() {
        val talk = radio().content().key(app.getString(R.string.talk))
        talk.touch(MotionEvent.ACTION_DOWN)
        assertEquals(listOf("down NORMAL"), controls.calls)
        talk.touch(MotionEvent.ACTION_UP)
        assertEquals(listOf("down NORMAL", "up"), controls.calls)
    }

    @Test
    fun cancelledTouchEndsTheTalk() {
        val talk = radio().content().key(app.getString(R.string.talk))
        talk.touch(MotionEvent.ACTION_DOWN)
        talk.touch(MotionEvent.ACTION_CANCEL)
        assertEquals(listOf("down NORMAL", "up"), controls.calls)
    }

    @Test
    fun pausingEndsTheTalk() {
        setUpPrefs()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        controller.get().controls = controls
        controller.get().content().key(app.getString(R.string.talk)).touch(MotionEvent.ACTION_DOWN)
        controller.pause()
        assertEquals(listOf("down NORMAL", "up"), controls.calls)
    }

    @Test
    fun screenReaderClicksToggleTalk() {
        val talk = radio().content().key(app.getString(R.string.talk))
        talk.performClick()
        talk.performClick()
        talk.performClick()
        assertEquals(listOf("down NORMAL", "up", "down NORMAL"), controls.calls)
    }

    @Test
    fun chosenVoiceIsUsedAndSoundKeysSend() {
        val content = radio().content()
        content.key(app.getString(R.string.voice_robot)).performClick()
        content.key(app.getString(R.string.sound_quack)).performClick()
        content.key(app.getString(R.string.talk)).touch(MotionEvent.ACTION_DOWN)
        assertEquals(listOf("sound 4", "down ROBOT"), controls.calls)
    }

    @Test
    fun volumeKeysTalkAndIgnoreRepeats() {
        val activity = radio()
        assertTrue(activity.volume(KeyEvent.ACTION_DOWN))
        assertTrue(activity.volume(KeyEvent.ACTION_DOWN, repeat = 1))
        assertTrue(activity.volume(KeyEvent.ACTION_DOWN, repeat = 2))
        assertTrue(activity.volume(KeyEvent.ACTION_UP))
        assertEquals(listOf("down NORMAL", "up"), controls.calls)
    }

    @Test
    fun talkLastsUntilBothVolumeKeysAreReleased() {
        val activity = radio()
        activity.volume(KeyEvent.ACTION_DOWN)
        activity.volume(KeyEvent.ACTION_DOWN, code = KeyEvent.KEYCODE_VOLUME_UP)
        activity.volume(KeyEvent.ACTION_UP)
        assertEquals(listOf("down NORMAL"), controls.calls)
        activity.volume(KeyEvent.ACTION_UP, code = KeyEvent.KEYCODE_VOLUME_UP)
        assertEquals(listOf("down NORMAL", "up"), controls.calls)
    }

    @Test
    fun volumeKeysAreLeftAloneWhenTurnedOff() {
        val activity = radio()
        activity.volumeKeysTalk(false)
        activity.volume(KeyEvent.ACTION_DOWN)
        assertEquals(emptyList<String>(), controls.calls)
    }

    @Test
    fun talkingWithoutTheMicShowsTheCard() {
        val activity = radio()
        shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
        activity.content().key(app.getString(R.string.talk)).touch(MotionEvent.ACTION_DOWN)
        assertEquals(Screen.MIC, activity.screen)
        assertEquals(emptyList<String>(), controls.calls)
    }

    @Test
    fun gearNeedsTheFullTwoSeconds() {
        val activity = radio()
        val gear = activity.content().key(app.getString(R.string.settings_gear))
        val looper = shadowOf(android.os.Looper.getMainLooper())

        gear.touch(MotionEvent.ACTION_DOWN)
        looper.idleFor(Duration.ofMillis(1900))
        gear.touch(MotionEvent.ACTION_UP)
        looper.idleFor(Duration.ofMillis(500))
        assertEquals(Screen.RADIO, activity.screen)

        gear.touch(MotionEvent.ACTION_DOWN)
        looper.idleFor(Duration.ofMillis(2000))
        assertEquals(Screen.SETTINGS, activity.screen)
    }

    @Test
    fun backDoesNotLeaveTheRadio() {
        val activity = radio()
        @Suppress("DEPRECATION")
        activity.onBackPressed()
        assertEquals(Screen.RADIO, activity.screen)
        assertTrue(!activity.isFinishing)
    }

    @Test
    fun codeEntryFillsErasesAndContinuesWhenFull() {
        var entered: List<Int>? = null
        val activity = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val page = Screens(activity, Skin.TOY.palette).enterCode({ entered = it }, {})
        fun tap(picture: String) = page.key(app.getString(R.string.picture, picture)).performClick()
        val erase = page.key(app.getString(R.string.backspace))

        erase.performClick()
        listOf("🐶", "🐱", "🐸", "🦁", "🍕").forEach(::tap)
        erase.performClick()
        listOf("🚗").forEach(::tap)
        assertNull(entered)
        tap("🎈")
        assertEquals(listOf(0, 1, 2, 3, 6, 11), entered)
    }

    @Test
    fun setupFromAnEnteredCodeAsksForTheAnimal() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        assertEquals(Screen.CHOOSE, activity.screen)
        activity.content().key(app.getString(R.string.have_code)).performClick()
        repeat(6) { activity.content().key(app.getString(R.string.picture, "🐶")).performClick() }
        assertEquals(Screen.AVATAR, activity.screen)
        assertEquals("0-0-0-0-0-0", Prefs(app).code)
    }

    @Test
    fun prefsRoundTrip() {
        val first = Prefs(app)
        val id = first.deviceId
        first.avatar = 5
        first.code = "0-1-2-3-4-5"
        first.key = ByteArray(16) { it.toByte() }
        first.voice = Voice.MONSTER
        first.skin = Skin.JUNGLE
        first.volumeKeysTalk = false
        first.radioOn = false

        val again = Prefs(app)
        assertNotEquals(0L, id)
        assertEquals(id, again.deviceId)
        assertEquals(5, again.avatar)
        assertEquals("0-1-2-3-4-5", again.code)
        assertEquals(List(16) { it.toByte() }, again.key!!.toList())
        assertEquals(Voice.MONSTER, again.voice)
        assertEquals(Skin.JUNGLE, again.skin)
        assertEquals(false, again.volumeKeysTalk)
        assertEquals(false, again.radioOn)

        again.code = "0-1-2-3-4-5"
        assertEquals(16, again.key!!.size)
        again.code = "1-1-1-1-1-1"
        assertNull(again.key)
    }

    @Test
    fun serviceWithoutACodeStopsItself() {
        val controller = Robolectric.buildService(WalkieService::class.java).create()
        controller.startCommand(0, 1)
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
        controller.destroy()
    }

    @Test
    fun serviceWithACodeRunsAndTurnsOff() {
        setUpPrefs().key = ByteArray(16)
        val controller = Robolectric.buildService(WalkieService::class.java).create()
        val service = controller.get()
        // A START_STICKY restart delivers a null intent.
        service.onStartCommand(null, 0, 1)
        assertTrue(!shadowOf(service).isStoppedBySelf)
        var state: UiState? = null
        service.observe { state = it }
        assertEquals(true, state!!.radioOn)

        service.talkDown(Voice.NORMAL)
        service.talkUp()
        service.sendSound(2)
        assertEquals(2, state!!.lastSound)

        service.onStartCommand(Intent(app, WalkieService::class.java).setAction(WalkieService.ACTION_OFF), 0, 2)
        assertEquals(false, state!!.radioOn)
        assertEquals(false, Prefs(app).radioOn)
        assertTrue(shadowOf(service).isStoppedBySelf)
        controller.destroy()
    }
}
