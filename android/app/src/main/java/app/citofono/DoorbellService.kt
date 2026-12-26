package app.citofono

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.net.wifi.WifiManager
import android.app.NotificationManager
import kotlin.concurrent.thread

/** Servizio in primo piano che tiene viva la registrazione SIP per ricevere la chiamata. */
class DoorbellService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var lastRefetch = 0L
    private var netRegistered = false
    private val reconnectRunnable = Runnable { Engine.ensureConnected() }
    private val netCallback = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: android.net.Network) { scheduleNetworkCheck() }
        override fun onLost(network: android.net.Network) { scheduleNetworkCheck() }
    }
    private val onChange = { updateNotification() }

    private fun scheduleNetworkCheck() {
        main.removeCallbacks(reconnectRunnable)
        main.postDelayed(reconnectRunnable, 2000)
    }

    private fun syncLocks(keepAwake: Boolean) {
        if (keepAwake) {
            if (wake == null) {
                wake = getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "citofono:sip").apply { acquire() }
            }
            if (wifi == null) {
                wifi = getSystemService(WifiManager::class.java)
                    .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "citofono:sip").apply { acquire() }
            }
        } else {
            try { if (wake?.isHeld == true) wake?.release() } catch (_: Exception) {}
            try { if (wifi?.isHeld == true) wifi?.release() } catch (_: Exception) {}
            wake = null
            wifi = null
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Engine.createChannels(this)
        startForeground(1, buildNotification("Avvio…"), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        syncLocks(Prefs(this).keepAwake)
        Engine.listeners.add(onChange)
        Engine.onAuthFailed = { refetchAccount(force = false) }
        try {
            getSystemService(android.net.ConnectivityManager::class.java).registerDefaultNetworkCallback(netCallback)
            netRegistered = true
        } catch (_: Exception) {}
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = Prefs(this)
        syncLocks(prefs.keepAwake)
        Engine.start(this)
        Engine.applyPowerProfile(prefs.keepAwake)
        if (prefs.hasSipAccount) {
            Engine.register(prefs.sipUser, prefs.sipPassword, prefs.sipRealm)
        } else {
            refetchAccount(force = true)
        }
        return START_STICKY
    }

    /** Riscarica le credenziali SIP dal cloud (login + sipdata) e registra. */
    private fun refetchAccount(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastRefetch < 60_000) return
        lastRefetch = now
        val prefs = Prefs(this)
        if (!prefs.hasLogin) { Engine.log("manca email/password"); return }
        thread(name = "cloud") {
            try {
                Engine.log("login al cloud Urmet…")
                val acc = CloudClient.fetchSipAccount(prefs.email, prefs.password)
                prefs.sipUser = acc.user; prefs.sipPassword = acc.password; prefs.sipRealm = acc.realm
                Engine.log("credenziali SIP ottenute")
                main.post { Engine.register(acc.user, acc.password, acc.realm) }
            } catch (e: Exception) {
                Engine.log("cloud: ${e.message}")
                main.postDelayed({ refetchAccount(force = true) }, 60_000)
            }
        }
    }

    private fun buildNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, Engine.CH_SERVICE)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle("Citofono attivo")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    private fun updateNotification() {
        val ok = Engine.registration.startsWith("Ok")
        getSystemService(NotificationManager::class.java)
            .notify(1, buildNotification(if (ok) "In ascolto del campanello" else "Registrazione: ${Engine.registration}"))
    }

    override fun onDestroy() {
        main.removeCallbacks(reconnectRunnable)
        if (netRegistered) {
            try { getSystemService(android.net.ConnectivityManager::class.java).unregisterNetworkCallback(netCallback) } catch (_: Exception) {}
        }
        Engine.listeners.remove(onChange)
        Engine.onAuthFailed = null
        Engine.stop()
        syncLocks(false)
        super.onDestroy()
    }

    companion object {
        fun start(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, DoorbellService::class.java))
        }
        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, DoorbellService::class.java))
        }
    }
}
