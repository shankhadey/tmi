package family.roger.app

import android.content.Context
import android.content.res.ColorStateList
import android.media.AudioManager
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import family.roger.core.PictureCode

interface SettingsActions {
    fun skin(skin: Skin)
    fun animal(avatar: Int)
    fun volumeKeysTalk(on: Boolean)
    fun newCode()
    fun lockToApp()
    fun radioOff()
    fun close()
}

private val SKIN_NAMES = listOf(R.string.skin_toy, R.string.skin_space, R.string.skin_jungle)

/** The grown-up page. The only one that may scroll. */
// A framework Switch: the app deliberately has no support libraries.
@android.annotation.SuppressLint("UseSwitchCompatOrMaterialCode")
fun settingsView(context: Context, prefs: Prefs, actions: SettingsActions): View {
    val palette = prefs.skin.palette
    val screens = Screens(context, palette)
    val page = column(context)
    page.setPadding(page.dp(16), page.dp(8), page.dp(16), page.dp(24))

    fun key(description: Int, glyph: String, face: Int, onClick: () -> Unit) =
        Key(context, context.getString(description)).also {
            it.glyph = glyph
            it.face = face
            it.ring = palette.accent
            it.glyphScale = 0.34f
            it.setOnClickListener { _ -> onClick() }
        }

    fun wordKey(id: Int, face: Int, onClick: () -> Unit) = key(id, context.getString(id), face, onClick)

    fun heading(id: Int) =
        page.add(label(context, context.getString(id), 18f, palette.onBackground, bold = true), top = 20)

    val header = LinearLayout(context)
    val title = label(context, context.getString(R.string.settings_title), 27f, palette.onBackground, bold = true)
    header.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
    val close = key(R.string.close, "✕", palette.key, actions::close).apply {
        round = true
        glyphScale = 0.45f
    }
    header.addView(close, LinearLayout.LayoutParams(header.dp(60), header.dp(60)))
    page.add(header, height = 60)

    heading(R.string.skin)
    val skins = LinearLayout(context)
    Skin.entries.forEachIndexed { i, skin ->
        val choice = wordKey(SKIN_NAMES[i], skin.palette.body) { actions.skin(skin) }.apply {
            ink = skin.palette.onBody
            ring = skin.palette.talk
            isSelected = skin == prefs.skin
        }
        val params = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        if (i > 0) params.marginStart = skins.dp(8)
        skins.addView(choice, params)
    }
    page.add(skins, height = 68, top = 8)

    heading(R.string.your_animal)
    page.add(screens.animals(prefs.avatar, 5) { actions.animal(it) }, top = 8)

    heading(R.string.volume)
    val audio = context.getSystemService(AudioManager::class.java)
    val volume = SeekBar(context).apply {
        contentDescription = context.getString(R.string.volume)
        max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        progress = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        progressTintList = ColorStateList.valueOf(palette.talk)
        progressBackgroundTintList = ColorStateList.valueOf(palette.onBackground)
        thumbTintList = ColorStateList.valueOf(palette.talk)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                if (fromUser) audio.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0)
            }

            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
    }
    page.add(volume, height = 56)

    val keys = Switch(context).apply {
        text = context.getString(R.string.volume_keys)
        textSize = 18f
        setTextColor(palette.onBackground)
        typeface = BOLD
        isChecked = prefs.volumeKeysTalk
        thumbTintList = ColorStateList.valueOf(palette.talk)
        setOnCheckedChangeListener { _, on -> actions.volumeKeysTalk(on) }
    }
    page.add(keys, height = 64, top = 8)

    heading(R.string.secret_code)
    val reveal = column(context)
    page.add(wordKey(R.string.show_code, palette.key) {
        if (reveal.childCount > 0) {
            reveal.removeAllViews()
        } else {
            PictureCode.decode(prefs.code.orEmpty())?.let { reveal.add(screens.codePictures(it), top = 12) }
        }
    }, height = 64, top = 8)
    page.add(reveal)
    page.add(wordKey(R.string.new_code, palette.key, actions::newCode), height = 64, top = 10)

    page.add(wordKey(R.string.lock_app, palette.key, actions::lockToApp), height = 64, top = 28)
    page.add(label(context, context.getString(R.string.lock_hint), 15f, palette.onBackground), top = 6)
    page.add(wordKey(R.string.radio_off, 0xFFD84343.toInt(), actions::radioOff), height = 64, top = 28)

    return ScrollView(context).apply {
        isFillViewport = true
        addView(page)
    }
}
