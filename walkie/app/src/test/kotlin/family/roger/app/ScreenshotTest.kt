package family.roger.app

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import family.roger.core.Peer
import family.roger.core.Voice
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private val nothing = object : RadioActions, SettingsActions {
    override fun talkDown() = Unit
    override fun talkUp() = Unit
    override fun sound(sound: Int) = Unit
    override fun voice(voice: Voice) = Unit
    override fun openSettings() = Unit
    override fun turnOn() = Unit
    override fun skin(skin: Skin) = Unit
    override fun animal(avatar: Int) = Unit
    override fun volumeKeysTalk(on: Boolean) = Unit
    override fun newCode() = Unit
    override fun lockToApp() = Unit
    override fun radioOff() = Unit
    override fun close() = Unit
}

private val friend = Peer(2, 1)
private val ready = UiState(peers = listOf(friend), phase = Phase.READY)

private val radioStates = mapOf(
    "searching" to UiState(),
    "ready" to ready,
    "talking" to ready.copy(phase = Phase.TALKING, level = 0.7f),
    "listening" to ready.copy(phase = Phase.LISTENING, level = 0.8f, speakerAvatar = 1),
    "nowifi" to UiState(wifi = false),
    "off" to UiState(radioOn = false),
    "three_friends" to ready.copy(peers = listOf(friend, Peer(3, 3), Peer(4, 6))),
    "sound" to ready.copy(lastSound = 4, level = 0.6f, speakerAvatar = 1),
)

/** Not assertions about pixels: these PNGs in build/screens are for eyes. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xhdpi")
class ScreenshotTest {
    private fun activity(): Activity {
        val activity = Robolectric.buildActivity(Activity::class.java).get()
        activity.setTheme(R.style.Theme_Roger)
        return activity
    }

    private fun shoot(name: String, view: View, palette: Palette, width: Int = 412, height: Int = 915) {
        val density = view.resources.displayMetrics.density
        val w = (width * density).toInt()
        val h = (height * density).toInt()
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, w, h)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(palette.background)
        view.draw(canvas)
        val folder = File("build/screens").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun radio(skin: Skin, state: UiState) =
        RadioView(activity(), skin.palette, Voice.NORMAL, nothing).apply { show(state) }

    @Test
    fun setupScreens() {
        val context = activity()
        val palette = Skin.TOY.palette
        val screens = Screens(context, palette)
        shoot("setup_choose", screens.choose({}, {}, null), palette)
        shoot("setup_show_code", screens.showCode(listOf(0, 7, 3, 4, 9, 11), {}, {}), palette)
        val enter = screens.enterCode({}, {})
        listOf("🐶", "🚀", "🦁").forEach { enter.key(context.getString(R.string.picture, it)).performClick() }
        shoot("setup_enter_code", enter, palette)
        shoot("setup_avatar", screens.avatar(1, {}, {}), palette)
        shoot("setup_permission", screens.permission {}, palette)
        shoot("mic_denied", screens.micDenied(false, {}, {}), palette)
    }

    @Test
    fun setupScreensSmall() {
        val context = activity()
        val palette = Skin.TOY.palette
        val screens = Screens(context, palette)
        shoot("small_setup_choose", screens.choose({}, {}, {}), palette, 360, 568)
        shoot("small_setup_show_code", screens.showCode(listOf(0, 7, 3, 4, 9, 11), {}, {}), palette, 360, 568)
        shoot("small_setup_enter_code", screens.enterCode({}, {}), palette, 360, 568)
        shoot("small_setup_avatar", screens.avatar(1, {}, {}), palette, 360, 568)
        shoot("small_setup_permission", screens.permission {}, palette, 360, 568)
        shoot("small_mic_denied", screens.micDenied(true, {}, {}), palette, 360, 568)
    }

    @Test
    fun radioStatesInEverySkin() {
        for (skin in Skin.entries) {
            for ((name, state) in radioStates) {
                shoot("radio_${skin.name.lowercase()}_$name", radio(skin, state), skin.palette)
            }
        }
    }

    @Test
    fun radioSizes() {
        for ((width, height) in listOf(360 to 640, 360 to 568, 600 to 960)) {
            RuntimeEnvironment.setQualifiers("w${width}dp-h${height}dp-xhdpi")
            shoot("radio_ready_${width}x$height", radio(Skin.TOY, ready), Skin.TOY.palette, width, height)
        }
    }

    @Test
    fun settings() {
        val context = activity()
        val prefs = Prefs(context)
        prefs.code = "0-7-3-4-9-11"
        for (skin in Skin.entries) {
            prefs.skin = skin
            shoot("settings_${skin.name.lowercase()}", settingsView(context, prefs, nothing), skin.palette, 412, 1200)
        }
    }
}
