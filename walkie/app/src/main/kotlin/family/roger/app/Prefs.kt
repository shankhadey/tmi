package family.roger.app

import android.content.Context
import android.util.Base64
import family.roger.core.Voice
import java.security.SecureRandom

class Prefs(context: Context) {
    private val store = context.getSharedPreferences("roger", Context.MODE_PRIVATE)

    val deviceId: Long
        get() {
            var id = store.getLong("deviceId", 0L)
            if (id == 0L) {
                while (id == 0L) id = SecureRandom().nextLong()
                store.edit().putLong("deviceId", id).apply()
            }
            return id
        }

    var avatar: Int
        get() = store.getInt("avatar", 0)
        set(value) = store.edit().putInt("avatar", value).apply()

    /** Changing the code drops the key derived from the old one. */
    var code: String?
        get() = store.getString("code", null)
        set(value) {
            if (value == code) return
            store.edit().putString("code", value).remove("key").apply()
        }

    var key: ByteArray?
        get() = store.getString("key", null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        set(value) = store.edit()
            .putString("key", value?.let { Base64.encodeToString(it, Base64.NO_WRAP) })
            .apply()

    var voice: Voice
        get() = Voice.entries.firstOrNull { it.name == store.getString("voice", null) } ?: Voice.NORMAL
        set(value) = store.edit().putString("voice", value.name).apply()

    var skin: Skin
        get() = Skin.entries.firstOrNull { it.name == store.getString("theme", null) } ?: Skin.TOY
        set(value) = store.edit().putString("theme", value.name).apply()

    var volumeKeysTalk: Boolean
        get() = store.getBoolean("volumeKeysTalk", true)
        set(value) = store.edit().putBoolean("volumeKeysTalk", value).apply()

    var radioOn: Boolean
        get() = store.getBoolean("radioOn", true)
        set(value) = store.edit().putBoolean("radioOn", value).apply()

    var setupDone: Boolean
        get() = store.getBoolean("setupDone", false)
        set(value) = store.edit().putBoolean("setupDone", value).apply()

    var askedBattery: Boolean
        get() = store.getBoolean("askedBattery", false)
        set(value) = store.edit().putBoolean("askedBattery", value).apply()
}
