package cz.prucha.radaralert

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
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
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object Updater {
    private const val API = "https://api.github.com/repos/michalprucha/radar-log/releases/tags/android-latest"
    const val ACTION = "cz.prucha.radaralert.UPDATE"

    class Info(val build: Int, val url: String, val size: Long)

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
                    val a = assets.getJSONObject(0)
                    info = Info(m.groupValues[1].toInt(), a.getString("browser_download_url"), a.optLong("size"))
                }
            } catch (e: Exception) {
            }
            main.post { onResult(info) }
        }.start()
    }

    /** Appka je na obrazovce; tiché instalaci to brání, ukončila by ji pod rukama. */
    @Volatile var foreground = false
    private var scheduled: Runnable? = null
    private var downloading = false

    fun file(ctx: Context, build: Int) = File(ctx.filesDir, "update-$build.apk")

    fun cleanup(ctx: Context, keep: Int = -1) {
        ctx.filesDir.listFiles()?.filter { it.name.startsWith("update-") && it.name != "update-$keep.apk" }?.forEach { it.delete() }
    }

    fun download(ctx: Context, info: Info, onDone: (String?) -> Unit) {
        val f = file(ctx, info.build)
        if (f.exists()) { onDone(null); return }
        if (downloading) return
        downloading = true
        Thread {
            var err: String? = null
            val tmp = File(ctx.filesDir, "update-tmp")
            try {
                cleanup(ctx)
                val c = URL(info.url).openConnection() as HttpURLConnection
                c.connectTimeout = 15000
                c.readTimeout = 30000
                c.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                if (info.size > 0 && tmp.length() != info.size) throw java.io.IOException("neúplný soubor")
                if (!tmp.renameTo(f)) throw java.io.IOException("soubor nejde uložit")
            } catch (e: Exception) {
                tmp.delete()
                err = e.message ?: e.javaClass.simpleName
            }
            main.post { downloading = false; onDone(err) }
        }.start()
    }

    /** Instalace ukončí appku, proto jen když se nejede, nenaviguje a radar není připojený. */
    fun idle(): Boolean = !Trip.active && !Nav.active && !Home.guide && RadarService.status in IDLE

    private val IDLE = setOf("Nepřipojeno", "Odpojeno", "Připojuji…", "Chyba připojení", "Radar nenalezen", "Zapni Bluetooth", "Vyber radar", "Bluetooth zapnut, připojuji…", RadarService.OUT_OF_RANGE)

    /** Po opuštění appky počká, jestli se uživatel hned nevrátí. */
    fun schedule(ctx: Context, build: Int) {
        cancel()
        val app = ctx.applicationContext
        val r = Runnable { if (!foreground && idle()) install(app, build, true) {} }
        scheduled = r
        main.postDelayed(r, 8000)
    }

    fun cancel() {
        scheduled?.let { main.removeCallbacks(it) }
        scheduled = null
    }

    fun install(ctx: Context, build: Int, silent: Boolean, onMsg: (String) -> Unit) {
        Thread {
            try {
                val pi = ctx.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                if (silent && Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                val id = pi.createSession(params)
                val session = pi.openSession(id)
                file(ctx, build).inputStream().use { input ->
                    session.openWrite("app", 0, -1).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
                if (silent && (foreground || !idle())) { session.abandon(); return@Thread }
                // po instalaci znovu spustit hlídání radaru, po ruční i dát vědět
                val restart = RadarService.instance != null && RadarService.status != "Odpojeno"
                ctx.getSharedPreferences("radar", 0).edit().putBoolean("updRestart", restart).putBoolean("updNotify", !silent).commit()
                val i = Intent(ctx, UpdateReceiver::class.java).setAction(ACTION).putExtra("silent", silent).putExtra("build", build)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val pending = PendingIntent.getBroadcast(ctx, id, i, flags)
                session.commit(pending.intentSender)
                session.close()
                main.post { onMsg("Potvrď instalaci") }
            } catch (e: Exception) {
                main.post { onMsg("Aktualizace selhala: " + e.message) }
            }
        }.start()
    }
}

/** Po tiché aktualizaci obnoví službu radaru, kterou instalace ukončila. */
class ReplacedReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val p = c.getSharedPreferences("radar", 0)
        val restart = p.getBoolean("updRestart", false)
        val notify = p.getBoolean("updNotify", false)
        p.edit().remove("updRestart").remove("updNotify").apply()
        if (restart) try { c.startForegroundService(Intent(c, RadarService::class.java).setAction("auto")) } catch (e: Exception) {}
        if (notify) sayUpdated(c)
    }

    /** Android nedovolí appku po instalaci otevřít samu, proto oznámení. */
    private fun sayUpdated(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("update", "Aktualizace", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(21, Notification.Builder(c, "update").setSmallIcon(R.drawable.i_radar)
            .setContentTitle("Aktualizováno").setContentText("Klepni pro otevření")
            .setContentIntent(open).setAutoCancel(true).build())
    }
}

class UpdateReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(c: Context, i: Intent) {
        val st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)
        if (i.getBooleanExtra("silent", false)) {
            if (st == PackageInstaller.STATUS_SUCCESS) return
            // systém chce potvrzení: z pozadí se neptat, příště nabídnout tlačítko
            if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                try { c.packageManager.packageInstaller.abandonSession(i.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)) } catch (e: Exception) {}
            }
            c.getSharedPreferences("radar", 0).edit().putInt("updManual", i.getIntExtra("build", 0)).remove("updRestart").apply()
        } else if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                c.startActivity(confirm)
            }
        } else if (st != PackageInstaller.STATUS_SUCCESS) {
            c.getSharedPreferences("radar", 0).edit().remove("updRestart").remove("updNotify").apply()
            val m = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "chyba $st"
            Toast.makeText(c, "Aktualizace: $m", Toast.LENGTH_LONG).show()
        }
    }
}
