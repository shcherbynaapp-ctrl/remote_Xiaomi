package app.tvremote.xiaomi

import android.content.Context
import app.tvremote.xiaomi.net.Kind
import org.json.JSONArray
import org.json.JSONObject

data class SavedTv(val id: String, val name: String, val host: String, val kind: Kind, val paired: Boolean = false)

data class AppTile(val name: String, val pkg: String, val color: Int, val letter: String)

/** Everything the app remembers, in one SharedPreferences file. */
class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)

    var tvs: List<SavedTv>
        get() = runCatching {
            val a = JSONArray(p.getString("tvs", "[]"))
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                SavedTv(o.getString("id"), o.getString("name"), o.optString("host"), Kind.valueOf(o.getString("kind")), o.optBoolean("paired"))
            }
        }.getOrDefault(emptyList())
        set(v) {
            val a = JSONArray()
            v.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("host", it.host).put("kind", it.kind.name).put("paired", it.paired)) }
            p.edit().putString("tvs", a.toString()).apply()
        }

    fun upsert(tv: SavedTv) { tvs = listOf(tv) + tvs.filter { it.id != tv.id } }
    fun forget(id: String) { tvs = tvs.filter { it.id != id }; if (currentId == id) currentId = null }

    var currentId: String?
        get() = p.getString("current", null)
        set(v) = p.edit().putString("current", v).apply()

    val current: SavedTv? get() = currentId?.let { id -> tvs.firstOrNull { it.id == id } }

    var theme: String get() = p.getString("theme", "system")!!; set(v) = p.edit().putString("theme", v).apply()
    var haptic: Int get() = p.getInt("haptic", 1); set(v) = p.edit().putInt("haptic", v).apply()
    var big: Boolean get() = p.getBoolean("big", false); set(v) = p.edit().putBoolean("big", v).apply()
    var lefty: Boolean get() = p.getBoolean("lefty", false); set(v) = p.edit().putBoolean("lefty", v).apply()
    var volKeys: Boolean get() = p.getBoolean("volKeys", true); set(v) = p.edit().putBoolean("volKeys", v).apply()
    var awake: Boolean get() = p.getBoolean("awake", true); set(v) = p.edit().putBoolean("awake", v).apply()
    var irPower: Int get() = p.getInt("irPower", 0); set(v) = p.edit().putInt("irPower", v).apply()
    var onboarded: Boolean get() = p.getBoolean("onboarded", false); set(v) = p.edit().putBoolean("onboarded", v).apply()

    var recentTexts: List<String>
        get() = p.getString("recent", "")!!.split('\n').filter { it.isNotBlank() }
        set(v) = p.edit().putString("recent", v.take(6).joinToString("\n")).apply()

    var customApps: List<String>
        get() = p.getString("customApps", "")!!.split('\n').filter { it.isNotBlank() }
        set(v) = p.edit().putString("customApps", v.distinct().take(12).joinToString("\n")).apply()

    companion object {
        val APPS = listOf(
            AppTile("YouTube", "com.google.android.youtube.tv", 0xFFFF3B30.toInt(), "Y"),
            AppTile("Netflix", "com.netflix.ninja", 0xFFC90914.toInt(), "N"),
            AppTile("Prime Video", "com.amazon.amazonvideo.livingroom", 0xFF1399D6.toInt(), "P"),
            AppTile("Disney+", "com.disney.disneyplus", 0xFF113CCF.toInt(), "D"),
            AppTile("MEGOGO", "com.megogo.application", 0xFF3D3DF5.toInt(), "M"),
            AppTile("Spotify", "com.spotify.tv.android", 0xFF1DB954.toInt(), "S"),
            AppTile("YT Music", "com.google.android.youtube.tvmusic", 0xFFE53935.toInt(), "♪"),
            AppTile("Twitch", "tv.twitch.android.app", 0xFF9146FF.toInt(), "T"),
            AppTile("Kodi", "org.xbmc.kodi", 0xFF17B2E7.toInt(), "K"),
            AppTile("VLC", "org.videolan.vlc", 0xFFFF8800.toInt(), "V"),
            AppTile("Plex", "com.plexapp.android", 0xFFE5A00D.toInt(), "P"),
            AppTile("Google Play", "com.android.vending", 0xFF01875F.toInt(), "G")
        )
    }
}
