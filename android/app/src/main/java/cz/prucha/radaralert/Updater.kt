package cz.prucha.radaralert

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object Updater {
    private const val API = "https://api.github.com/repos/michalprucha/radar-log/releases/tags/android-latest"
    const val ACTION = "cz.prucha.radaralert.UPDATE"

    class Info(val build: Int, val url: String)

    private val main = Handler(Looper.getMainLooper())

    fun check(onResult: (Info?) -> Unit) {
        Thread {
            var info: Info? = null
            try {
                val c = URL(API).openConnection() as HttpURLConnection
                c.connectTimeout = 8000
                c.readTimeout = 8000
                c.setRequestProperty("Accept", "application/vnd.github+json")
                val txt = c.inputStream.bufferedReader().use { it.readText() }
                val j = JSONObject(txt)
                val m = Regex("build (\\d+)").find(j.optString("name"))
                val assets = j.getJSONArray("assets")
                if (m != null && assets.length() > 0) {
                    info = Info(m.groupValues[1].toInt(), assets.getJSONObject(0).getString("browser_download_url"))
                }
            } catch (e: Exception) {
            }
            main.post { onResult(info) }
        }.start()
    }

    fun install(ctx: Context, url: String, onMsg: (String) -> Unit) {
        Thread {
            try {
                val pi = ctx.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                val id = pi.createSession(params)
                val session = pi.openSession(id)
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 15000
                c.readTimeout = 30000
                c.inputStream.use { input ->
                    session.openWrite("app", 0, -1).use { out ->
                        val buf = ByteArray(65536)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                        }
                        session.fsync(out)
                    }
                }
                val i = Intent(ctx, UpdateReceiver::class.java).setAction(ACTION)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val pending = PendingIntent.getBroadcast(ctx, id, i, flags)
                session.commit(pending.intentSender)
                session.close()
                main.post { onMsg("Aktualizace stažena, potvrď instalaci") }
            } catch (e: Exception) {
                main.post { onMsg("Aktualizace selhala: " + e.message) }
            }
        }.start()
    }
}

class UpdateReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(c: Context, i: Intent) {
        val st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)
        if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                c.startActivity(confirm)
            }
        } else if (st != PackageInstaller.STATUS_SUCCESS) {
            val m = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "chyba $st"
            Toast.makeText(c, "Aktualizace: $m", Toast.LENGTH_LONG).show()
        }
    }
}
