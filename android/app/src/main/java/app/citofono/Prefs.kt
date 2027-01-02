package app.citofono

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

data class DoorbellEvent(
    val type: String, // RING, GATE, DOOR, CAMERA
    val title: String,
    val detail: String,
    val timeMs: Long,
)

/** Credenziali dell'utente, configurazione modulo 1083/58A e storico locale eventi. */
class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("citofono", Context.MODE_PRIVATE)

    var email: String
        get() = sp.getString("email", "") ?: ""
        set(v) = sp.edit().putString("email", v).apply()

    var password: String
        get() = sp.getString("password", "") ?: ""
        set(v) = sp.edit().putString("password", v).apply()

    var sipUser: String
        get() = sp.getString("sipUser", "") ?: ""
        set(v) = sp.edit().putString("sipUser", v).apply()

    var sipPassword: String
        get() = sp.getString("sipPassword", "") ?: ""
        set(v) = sp.edit().putString("sipPassword", v).apply()

    var sipRealm: String
        get() = sp.getString("sipRealm", "") ?: ""
        set(v) = sp.edit().putString("sipRealm", v).apply()

    /** Il servizio parte al boot solo se l'utente lo ha attivato. */
    var enabled: Boolean
        get() = sp.getBoolean("enabled", false)
        set(v) = sp.edit().putBoolean("enabled", v).apply()

    var keepAwake: Boolean
        get() = sp.getBoolean("keep_awake", false)
        set(v) = sp.edit().putBoolean("keep_awake", v).apply()

    var dtmfModeName: String
        get() = sp.getString("dtmf_mode", DtmfMode.RFC2833.name) ?: DtmfMode.RFC2833.name
        set(v) = sp.edit().putString("dtmf_mode", v).apply()

    /** MAC del modulo 1083/58A (es. 00:1E:E0:XX:XX:XX), scoperto automaticamente o inserito in impostazioni. */
    var stationMac: String
        get() = sp.getString("station_mac", "") ?: ""
        set(v) = sp.edit().putString("station_mac", normalizeMac(v)).apply()

    var stationMacManual: Boolean
        get() = sp.getBoolean("station_mac_manual", false)
        set(v) = sp.edit().putBoolean("station_mac_manual", v).apply()

    var stationName: String
        get() = sp.getString("station_name", "") ?: ""
        set(v) = sp.edit().putString("station_name", v.trim()).apply()

    var customEntranceName: String
        get() = sp.getString("custom_entrance_name", "") ?: ""
        set(v) = sp.edit().putString("custom_entrance_name", v.trim()).apply()

    /** false = Intero 4:3 ottimizzato Urmet (default), true = Schermo pieno proporzionale. */
    var fullScreenVideo: Boolean
        get() = sp.getBoolean("fullscreen_video", false)
        set(v) = sp.edit().putBoolean("fullscreen_video", v).apply()

    val entranceTitle: String
        get() = customEntranceName.ifBlank { stationName.ifBlank { "Ingresso Principale" } }

    val hasStationMac: Boolean
        get() = stationMac.length == 17

    fun addEvent(type: String, title: String, detail: String) {
        val arr = runCatching { JSONArray(sp.getString("events_json", "[]") ?: "[]") }.getOrElse { JSONArray() }
        val next = JSONArray()
        next.put(JSONObject().apply {
            put("t", type)
            put("title", title)
            put("detail", detail)
            put("ts", System.currentTimeMillis())
        })
        val max = arr.length().coerceAtMost(24)
        for (i in 0 until max) next.put(arr.get(i))
        sp.edit().putString("events_json", next.toString()).apply()
    }

    fun recentEvents(limit: Int = 5): List<DoorbellEvent> {
        val arr = runCatching { JSONArray(sp.getString("events_json", "[]") ?: "[]") }.getOrElse { return emptyList() }
        val out = ArrayList<DoorbellEvent>(limit)
        val n = arr.length().coerceAtMost(limit)
        for (i in 0 until n) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(DoorbellEvent(o.optString("t"), o.optString("title"), o.optString("detail"), o.optLong("ts")))
        }
        return out
    }

    val hasLogin get() = email.isNotBlank() && password.isNotBlank()
    val hasSipAccount get() = sipUser.isNotBlank() && sipPassword.isNotBlank() && sipRealm.isNotBlank()

    fun clearSip() {
        sp.edit().remove("sipUser").remove("sipPassword").remove("sipRealm").apply()
    }
}
