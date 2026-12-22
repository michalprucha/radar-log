package cz.prucha.radaralert

import android.content.SharedPreferences

// Název radaru: vlastní jméno je vázané na adresu radaru, ke kterému patří.
object Radars {
    var diff = false      // připojený radar není ten pojmenovaný
    var prompt = false    // čeká dialog s upozorněním

    fun mac(p: SharedPreferences): String = p.getString("mac", "") ?: ""
    fun hw(p: SharedPreferences): String = p.getString("hw_name", "") ?: ""
    fun custom(p: SharedPreferences): String = p.getString("radar_custom", "") ?: ""
    fun customMac(p: SharedPreferences): String = p.getString("radar_custom_mac", "") ?: ""

    // vlastní jméno platí jen pro radar, ke kterému bylo uloženo
    fun ownName(p: SharedPreferences): String =
        if (custom(p).isNotEmpty() && customMac(p) == mac(p)) custom(p) else ""

    fun title(p: SharedPreferences): String = ownName(p).ifEmpty { "Magene L508" }

    fun line(p: SharedPreferences): String {
        val hw = hw(p)
        return if (hw.isNotEmpty()) title(p) + " · " + hw else title(p)
    }

    // krátké jméno pro tlačítko Připojit
    fun shortName(p: SharedPreferences): String =
        ownName(p).ifEmpty { hw(p).ifEmpty { "radar" } }

    fun onConnected(p: SharedPreferences, mac: String, name: String?) {
        val e = p.edit().putString("mac", mac)
        if (!name.isNullOrBlank()) e.putString("hw_name", name)
        else if (mac != mac(p)) e.putString("hw_name", "")
        e.apply()
        val cm = customMac(p)
        diff = custom(p).isNotEmpty() && cm.isNotEmpty() && cm != mac
        prompt = diff
    }

    fun onDisconnected() {
        diff = false
        prompt = false
    }

    fun setCustom(p: SharedPreferences, name: String, mac: String) {
        p.edit().putString("radar_custom", name.trim()).putString("radar_custom_mac", mac).apply()
        diff = false
        prompt = false
    }

    fun clearCustom(p: SharedPreferences) {
        p.edit().remove("radar_custom").remove("radar_custom_mac").apply()
        diff = false
        prompt = false
    }
}
