package app.citofono

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.widget.Toast
import org.json.JSONObject
import org.linphone.core.AVPFMode
import org.linphone.core.Account
import org.linphone.core.AudioDevice
import org.linphone.core.Call
import org.linphone.core.ChatMessage
import org.linphone.core.ChatRoom
import org.linphone.core.Core
import org.linphone.core.CoreListenerStub
import org.linphone.core.Factory
import org.linphone.core.InfoMessage
import org.linphone.core.LogCollectionState
import org.linphone.core.LogLevel
import org.linphone.core.LoggingService
import org.linphone.core.LoggingServiceListener
import org.linphone.core.MediaDirection
import org.linphone.core.MediaEncryption
import org.linphone.core.RegistrationState
import org.linphone.core.TransportType
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

enum class DtmfMode(val label: String) {
    RFC2833("RFC 2833"),
    SIP_INFO("SIP INFO"),
    BOTH("ENTRAMBI"),
}

data class ActionResult(val ok: Boolean, val message: String)

/** Riceve i tocchi sui pulsanti della notifica chiamata (Rispondi / Rifiuta). */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_ANSWER -> {
                Engine.answer()
                Engine.launchCallScreen()
            }
            ACTION_HANGUP -> Engine.hangup()
        }
    }
    companion object {
        const val ACTION_ANSWER = "app.citofono.ACTION_ANSWER"
        const val ACTION_HANGUP = "app.citofono.ACTION_HANGUP"
    }
}

/**
 * Logica SIP: core Linphone, scoperta 1083/58A, chiamate in ingresso, vista live e apertura porta/cancello.
 */
object Engine {
    const val TAG = "Citofono"
    const val CH_SERVICE = "service"
    const val CH_CALL = "call"
    const val NOTIF_CALL = 2

    const val DTMF_DOOR = '1'
    const val DTMF_GATE = '2'
    const val DTMF_NEXT_CAMERA = '3'
    const val DTMF_OPEN_AUDIO = '4'

    const val EARLY_MEDIA = true

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    var core: Core? = null
        private set

    var registration: String = "non avviato"
        private set
    var registrationState: RegistrationState = RegistrationState.None
        private set
    var currentCall: Call? = null
        private set
    var dtmfMode: DtmfMode = DtmfMode.RFC2833
        private set
    var speakerOn: Boolean = true
        private set
    var micOn: Boolean = true
        private set
    var isOutgoingCameraCall: Boolean = false
        private set
    var isUnlockOnlyCall: Boolean = false
        private set
    var cameraAudioOpen: Boolean = false
        private set

    private var ownUuid: String = ""
    private var unlockAutoHangup = false
    private var callAnswered = false
    private var callWasIncoming = false
    private var callEndedRecorded = false
    private val pendingDtmfs = ArrayDeque<Char>()
    private var flushingDtmf = false

    private val logLines = ArrayDeque<String>()
    val listeners = CopyOnWriteArrayList<() -> Unit>()
    var onAuthFailed: (() -> Unit)? = null

    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var callWake: PowerManager.WakeLock? = null

    private val fileExec = Executors.newSingleThreadExecutor()
    private var fileLogInstalled = false
    private val instanceUuidRx = Regex("\\+sip\\.instance=\"<urn:uuid:([^>]+)>\"", RegexOption.IGNORE_CASE)
    private val tailHexRx = Regex("-([0-9a-fA-F]{12})$")

    private fun appendFile(line: String) {
        val f = File(app.filesDir, "citofono.log")
        fileExec.execute {
            try {
                if (f.length() > 3_000_000) f.renameTo(File(app.filesDir, "citofono.log.1"))
                f.appendText(line + "\n")
            } catch (_: Exception) {}
        }
    }

    private fun installFileLog(factory: Factory) {
        if (fileLogInstalled) return
        fileLogInstalled = true
        factory.loggingService.addListener(object : LoggingServiceListener {
            override fun onLogMessageWritten(service: LoggingService, domain: String, level: LogLevel, message: String) {
                val t = java.text.SimpleDateFormat("MM-dd HH:mm:ss.SSS", java.util.Locale.ITALY).format(java.util.Date())
                appendFile("$t $level $message")
                // Censimento passivo dal 200 OK del REGISTER per scoprire eventuale 1083/58A senza push
                if (message.contains("+sip.instance=") && ::app.isInitialized) {
                    val p = Prefs(app)
                    if (!p.stationMacManual && (!p.hasStationMac || !isKnownStationMac(p.stationMac))) {
                        for (line in message.lineSequence()) {
                            if (!line.contains("+sip.instance=")) continue
                            if (line.contains("pn-tok") || line.contains("pn-type") || line.contains("app-id=")) continue
                            for (match in instanceUuidRx.findAll(line)) {
                                val uuid = match.groupValues.getOrNull(1) ?: continue
                                if (ownUuid.isNotEmpty() && uuid.equals(ownUuid, ignoreCase = true)) continue
                                val macHex = tailHexRx.find(uuid)?.groupValues?.getOrNull(1) ?: continue
                                val mac = normalizeMac(macHex)
                                if (isKnownStationMac(mac) && p.stationMac != mac) {
                                    p.stationMac = mac
                                    log("scoperto 1083/58A da registrazione SIP: $mac")
                                    notifyChanged()
                                    return
                                }
                            }
                        }
                    }
                }
            }
        })
    }

    fun log(msg: String) {
        Log.i(TAG, msg)
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ITALY).format(java.util.Date())
        synchronized(logLines) {
            logLines.addLast("$t $msg")
            while (logLines.size > 100) logLines.removeFirst()
        }
        notifyChanged()
    }

    fun logText(): String = synchronized(logLines) { logLines.joinToString("\n") }

    private fun notifyChanged() {
        main.post { listeners.forEach { it() } }
    }

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_SERVICE, "Stato servizio", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_CALL, "Campanello", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
    }

    @Synchronized
    fun start(ctx: Context) {
        app = ctx.applicationContext
        val prefs = Prefs(app)
        if (prefs.hasStationMac && !prefs.stationMacManual && !isKnownStationMac(prefs.stationMac)) {
            val bad = prefs.stationMac
            prefs.stationMac = ""
            log("rimosso MAC non valido ($bad), riavvio ricerca 1083/58A")
        }
        dtmfMode = runCatching { DtmfMode.valueOf(prefs.dtmfModeName) }.getOrDefault(DtmfMode.RFC2833)
        if (core != null) {
            applyPowerProfile(prefs.keepAwake)
            return
        }
        createChannels(app)
        val factory = Factory.instance()
        factory.setDebugMode(true, TAG)
        installFileLog(factory)
        factory.enableLogCollection(LogCollectionState.Disabled)
        val rcPath = File(app.filesDir, "linphonerc").absolutePath
        val c = factory.createCore(rcPath, null, app)
        ownUuid = c.config.getString("misc", "uuid", "") ?: ""
        c.addListener(listener)
        c.isVideoCaptureEnabled = false
        c.isVideoDisplayEnabled = true
        c.videoActivationPolicy = factory.createVideoActivationPolicy().apply {
            automaticallyAccept = true
            automaticallyInitiate = false
        }
        c.isKeepAliveEnabled = true
        c.autoIterateBackgroundSchedule = if (prefs.keepAwake) 50 else 250
        c.isNativeRingingEnabled = false
        c.isVibrationOnIncomingCallEnabled = false
        c.ring = null
        c.setUserAgent("UrmetCallForwarding-Android", "4.7.1")
        c.config.setInt("sip", "keepalive_period", 20000)
        c.config.setInt("sound", "tone_indications", 0)
        c.start()
        ownUuid = c.config.getString("misc", "uuid", "") ?: ""
        applyDtmfMode(c)
        core = c
        log("core avviato (tablet=${prefs.keepAwake})")
    }

    fun applyPowerProfile(keepAwake: Boolean) {
        val c = core ?: return
        val inCall = currentCall != null
        c.autoIterateBackgroundSchedule = if (keepAwake || inCall) 50 else 250
    }

    private fun acquireCallWake() {
        if (!::app.isInitialized) return
        if (callWake?.isHeld == true) return
        callWake = app.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "citofono:call")
            .apply { acquire(5 * 60 * 1000L) }
    }

    private fun releaseCallWake() {
        try {
            if (callWake?.isHeld == true) callWake?.release()
        } catch (_: Exception) {}
        callWake = null
    }

    private fun applyDtmfMode(c: Core) {
        c.useInfoForDtmf = dtmfMode == DtmfMode.SIP_INFO || dtmfMode == DtmfMode.BOTH
        c.useRfc2833ForDtmf = dtmfMode == DtmfMode.RFC2833 || dtmfMode == DtmfMode.BOTH
    }

    fun cycleDtmfMode(ctx: Context? = null): DtmfMode {
        val all = DtmfMode.values()
        dtmfMode = all[(dtmfMode.ordinal + 1) % all.size]
        val c = ctx?.applicationContext ?: if (::app.isInitialized) app else null
        if (c != null) Prefs(c).dtmfModeName = dtmfMode.name
        core?.let { applyDtmfMode(it) }
        log("modo DTMF -> ${dtmfMode.label}")
        notifyChanged()
        return dtmfMode
    }

    fun ensureConnected() {
        val c = core ?: return
        val acc = c.defaultAccount ?: return
        val st = acc.state
        if (st != RegistrationState.Ok && st != RegistrationState.Progress) {
            c.isNetworkReachable = true
            c.refreshRegisters()
            log("rete cambiata: aggiorno registrazione ($st)")
        }
    }

    fun networkLabel(ctx: Context): String {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "Offline"
        val base = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "5G / Mobile"
            else -> "Rete"
        }
        return if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) "$base + VPN" else base
    }

    fun callerDisplayName(call: Call? = currentCall): String =
        call?.remoteAddress?.displayName?.takeIf { it.isNotBlank() }
            ?: if (::app.isInitialized) Prefs(app).entranceTitle else "Ingresso Principale"

    fun stop() {
        stopRinging()
        releaseCallWake()
        pendingDtmfs.clear()
        core?.let {
            it.removeListener(listener)
            it.stop()
        }
        core = null
        currentCall = null
        registrationState = RegistrationState.None
        registration = "non avviato"
        notifyChanged()
    }

    fun register(user: String, password: String, realm: String, force: Boolean = false) {
        val c = core ?: return
        val existing = c.defaultAccount
        if (!force && existing != null) {
            val id = existing.params.identityAddress
            val st = existing.state
            if (id?.username == user && id.domain == realm &&
                (st == RegistrationState.Ok || st == RegistrationState.Progress)
            ) {
                return
            }
        }
        val factory = Factory.instance()
        c.clearAccounts()
        c.clearAllAuthInfo()
        c.addAuthInfo(factory.createAuthInfo(user, null, password, null, null, realm))
        val params = c.createAccountParams()
        params.identityAddress = factory.createAddress("sip:$user@$realm")
        val server = factory.createAddress("sip:$realm:5061")!!
        server.transport = TransportType.Tls
        params.serverAddress = server
        params.isRegisterEnabled = true
        params.expires = 600
        params.avpfMode = AVPFMode.Disabled
        params.avpfRrInterval = 0
        params.pushNotificationAllowed = false
        val account = c.createAccount(params)
        c.addAccount(account)
        c.defaultAccount = account
        log("registrazione SIP come ${user.take(3)}…@$realm")
    }

    /** Invia introduction_req sull'account condiviso per scoprire eventuale modulo 1083/58A. */
    fun discoverStation(): Boolean {
        val c = core ?: return false
        val selfAddr = c.defaultAccount?.params?.identityAddress ?: return false
        val crParams = c.createDefaultChatRoomParams().apply {
            backend = ChatRoom.Backend.Basic
            isEncryptionEnabled = false
            isGroupEnabled = false
        }
        val room = c.createChatRoom(crParams, selfAddr, arrayOf(selfAddr)) ?: return false
        val payload = JSONObject().apply {
            put("type", "introduction_req")
            put("id", System.currentTimeMillis())
            put("version", 2)
            put("channel", 0)
            put("ts", 0)
        }.toString()
        val msg = room.createMessageFromUtf8(payload) ?: return false
        msg.send()
        log("inviato introduction_req per ricerca 1083/58A")
        return true
    }

    private fun startStationCall(video: Boolean, queuedDigit: Char? = null): ActionResult {
        val c = core ?: return ActionResult(false, "Servizio non avviato")
        if (registrationState != RegistrationState.Ok) {
            return ActionResult(false, "Servizio non connesso al server Urmet")
        }
        if (currentCall != null) {
            return ActionResult(false, "Una chiamata è già in corso")
        }
        val prefs = Prefs(app)
        if (!prefs.hasStationMac) {
            discoverStation()
            return ActionResult(
                false,
                "Richiede 1083/58A (il 1083/58 apre solo in chiamata)"
            )
        }
        val realm = prefs.sipRealm.ifBlank { "sip.urmet.com" }
        val macColons = prefs.stationMac
        val macUser = macToSipUser(macColons)
        val target = Factory.instance().createAddress("sip:$macUser@$realm")
            ?: return ActionResult(false, "Indirizzo modulo non valido")

        val params = c.createCallParams(null)
            ?: return ActionResult(false, "Impossibile creare parametri chiamata")
        params.isAudioEnabled = true
        params.audioDirection = MediaDirection.SendRecv
        params.isVideoEnabled = true
        params.videoDirection = MediaDirection.RecvOnly
        if (c.isMediaEncryptionSupported(MediaEncryption.SRTP)) {
            params.mediaEncryption = MediaEncryption.SRTP
        }
        params.addCustomHeader("mac", macColons)

        pendingDtmfs.clear()
        if (queuedDigit != null) pendingDtmfs.addLast(queuedDigit)

        isOutgoingCameraCall = video
        isUnlockOnlyCall = !video
        unlockAutoHangup = !video
        cameraAudioOpen = false
        callAnswered = true
        callWasIncoming = false
        callEndedRecorded = false
        micOn = false
        c.isMicEnabled = false
        speakerOn = true

        val call = c.inviteAddressWithParams(target, params)
            ?: return ActionResult(false, "Chiamata al modulo 1083/58A non riuscita")
        currentCall = call
        acquireCallWake()
        applyPowerProfile(prefs.keepAwake)

        if (video) {
            prefs.addEvent("CAMERA", "Vista live avviata", prefs.entranceTitle)
            launchCallScreen()
            log("avvio vista live verso 1083/58A ($macColons)")
            return ActionResult(true, "Connessione video in corso…")
        }
        log("invio sblocco '$queuedDigit' a 1083/58A ($macColons)")
        return ActionResult(
            true,
            if (queuedDigit == DTMF_GATE) "Apertura cancello in corso…" else "Apertura porta in corso…"
        )
    }

    fun startLiveView(): ActionResult {
        val call = currentCall
        if (call != null && !isUnlockOnlyCall) {
            launchCallScreen()
            return ActionResult(true, "Apertura schermata video")
        }
        return startStationCall(video = true)
    }

    fun triggerGate(): ActionResult = triggerUnlock(DTMF_GATE, "GATE", "Cancello aperto", "Apertura cancello inviata")
    fun triggerDoor(): ActionResult = triggerUnlock(DTMF_DOOR, "DOOR", "Porta aperta", "Apertura porta inviata")

    private fun triggerUnlock(digit: Char, evType: String, evTitle: String, okToast: String): ActionResult {
        val call = currentCall
        if (call == null) {
            val res = startStationCall(video = false, queuedDigit = digit)
            if (res.ok && ::app.isInitialized) {
                Prefs(app).addEvent(evType, evTitle, "Da app")
                notifyChanged()
            }
            return res
        }
        val st = call.state
        if (st == Call.State.IncomingReceived || st == Call.State.IncomingEarlyMedia) {
            pendingDtmfs.addLast(digit)
            unlockAutoHangup = false
            answer()
            if (::app.isInitialized) Prefs(app).addEvent(evType, evTitle, "Durante squillo")
            notifyChanged()
            return ActionResult(true, "Rispondo e invio comando…")
        }
        if (st == Call.State.StreamsRunning || st == Call.State.Connected || st == Call.State.UpdatedByRemote) {
            enqueueDtmf(digit)
            if (::app.isInitialized) Prefs(app).addEvent(evType, evTitle, if (isOutgoingCameraCall) "Da vista live" else "In chiamata")
            notifyChanged()
            return ActionResult(true, okToast)
        }
        pendingDtmfs.addLast(digit)
        return ActionResult(true, "Comando in coda…")
    }

    private fun enqueueDtmf(ch: Char) {
        pendingDtmfs.addLast(ch)
        if (!flushingDtmf) flushNextDtmf(0L)
    }

    private fun flushNextDtmf(delayMs: Long) {
        if (pendingDtmfs.isEmpty()) {
            flushingDtmf = false
            if (unlockAutoHangup) {
                unlockAutoHangup = false
                main.postDelayed({
                    if (isUnlockOnlyCall) hangup()
                }, 1300L)
            }
            return
        }
        flushingDtmf = true
        main.postDelayed({
            val ch = pendingDtmfs.removeFirstOrNull()
            val call = currentCall
            val c = core
            if (ch != null && call != null && c != null) {
                applyDtmfMode(c)
                val rc = call.sendDtmf(ch)
                log("DTMF '$ch' (${dtmfMode.label}) rc=$rc")
            }
            flushNextDtmf(180L)
        }, delayMs)
    }

    private val listener = object : CoreListenerStub() {
        override fun onAccountRegistrationStateChanged(core: Core, account: Account, state: RegistrationState, message: String) {
            registrationState = state
            registration = when (state) {
                RegistrationState.Ok -> "Connesso"
                RegistrationState.Progress -> "Connessione in corso…"
                RegistrationState.Cleared -> "Disconnesso"
                RegistrationState.Failed -> "Errore: $message"
                else -> "$state ($message)"
            }
            log("registrazione: $state $message")
            if (state == RegistrationState.Ok && ::app.isInitialized && !Prefs(app).hasStationMac) {
                discoverStation()
            }
            if (state == RegistrationState.Failed && (message.contains("403", true) || message.contains("401", true))) {
                onAuthFailed?.invoke()
            }
            notifyChanged()
        }

        override fun onMessageReceived(core: Core, chatRoom: ChatRoom, message: ChatMessage) {
            val txt = message.utf8Text ?: return
            try {
                val obj = JSONObject(txt)
                if (obj.optString("type") == "introduction_resp" && ::app.isInitialized) {
                    val mac = normalizeMac(obj.optString("mac"))
                    val name = obj.optString("name").trim()
                    if (mac.isNotEmpty()) {
                        val p = Prefs(app)
                        if (!p.stationMacManual || !p.hasStationMac) {
                            p.stationMac = mac
                        }
                        if (name.isNotEmpty()) p.stationName = name
                        log("scoperto modulo 1083/58A: $mac ($name)")
                        notifyChanged()
                    }
                }
            } catch (_: Exception) {}
        }

        override fun onInfoReceived(core: Core, call: Call, message: InfoMessage) {
            val ct = message.content
            log("INFO ricevuto: ${ct?.type}/${ct?.subtype} len=${ct?.size ?: 0}")
        }

        override fun onDtmfReceived(core: Core, call: Call, dtmf: Int) {
            log("DTMF ricevuto: $dtmf")
        }

        override fun onCallStateChanged(core: Core, call: Call, state: Call.State, message: String) {
            log("chiamata: $state ${call.remoteAddress.asString()}")
            when (state) {
                Call.State.IncomingReceived, Call.State.IncomingEarlyMedia -> {
                    if (currentCall != null && currentCall != call) {
                        call.decline(org.linphone.core.Reason.Busy)
                        return
                    }
                    if (state == Call.State.IncomingReceived) {
                        currentCall = call
                        isOutgoingCameraCall = false
                        isUnlockOnlyCall = false
                        unlockAutoHangup = false
                        cameraAudioOpen = true
                        callAnswered = false
                        callWasIncoming = true
                        callEndedRecorded = false
                        speakerOn = true
                        micOn = true
                        core.isMicEnabled = true
                        pendingDtmfs.clear()

                        // Scoperta automatica MAC 1083/58A da indirizzo chiamante (se presente)
                        val fromMac = normalizeMac(call.remoteAddress.username ?: "")
                        if (fromMac.isNotEmpty() && !isLocallyAdministeredMac(fromMac) && ::app.isInitialized && !Prefs(app).stationMacManual) {
                            Prefs(app).stationMac = fromMac
                        }

                        acquireCallWake()
                        if (::app.isInitialized) applyPowerProfile(Prefs(app).keepAwake)
                        startRinging()
                        showCallNotification(call)
                        launchCallScreen()
                        val rv = call.remoteParams?.isVideoEnabled == true
                        log("video offerto dal citofono: $rv")
                        if (EARLY_MEDIA && rv) {
                            val p = core.createCallParams(call)
                            p?.isVideoEnabled = true
                            p?.videoDirection = MediaDirection.RecvOnly
                            call.acceptEarlyMediaWithParams(p)
                        }
                    }
                }
                Call.State.Connected, Call.State.StreamsRunning -> {
                    stopRinging()
                    if (!isUnlockOnlyCall) applyAudioRoute()
                    if (state == Call.State.StreamsRunning) {
                        if (!isUnlockOnlyCall) main.postDelayed({ applyAudioRoute() }, 250)
                        if (pendingDtmfs.isNotEmpty() && !flushingDtmf) {
                            flushNextDtmf(450L)
                        }
                    }
                }
                Call.State.UpdatedByRemote -> {
                    val remoteVid = call.remoteParams?.isVideoEnabled == true
                    val curVid = call.currentParams.isVideoEnabled
                    if (remoteVid && !curVid && !isUnlockOnlyCall) {
                        val p = core.createCallParams(call)
                        p?.isVideoEnabled = true
                        p?.videoDirection = MediaDirection.RecvOnly
                        val rc = call.acceptUpdate(p)
                        log("UpdatedByRemote video accettato rc=$rc")
                    }
                }
                Call.State.End, Call.State.Error, Call.State.Released -> {
                    if (currentCall == call || currentCall == null) {
                        val wasOutgoingStation = isOutgoingCameraCall || isUnlockOnlyCall
                        val wasVideo = isOutgoingCameraCall
                        if (state == Call.State.Error) {
                            val code = call.errorInfo.protocolCode
                            val phrase = call.errorInfo.phrase ?: "Errore"
                            log("errore chiamata: $phrase ($code)")
                            if (wasOutgoingStation && ::app.isInitialized) {
                                if (code == 404) {
                                    val p = Prefs(app)
                                    if (!p.stationMacManual && p.hasStationMac) {
                                        p.stationMac = ""
                                        log("MAC non trovato (404), ritento ricerca 1083/58A")
                                        discoverStation()
                                    }
                                    main.post {
                                        Toast.makeText(
                                            app,
                                            "Modulo 1083/58A non trovato (404): verifica il MAC in Impostazioni",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                } else {
                                    val msg = (if (wasVideo) "Vista live fallita: " else "Apertura fallita: ") + "$phrase ($code)"
                                    main.post { Toast.makeText(app, msg, Toast.LENGTH_LONG).show() }
                                }
                            }
                        }
                        if (callWasIncoming && !callEndedRecorded && ::app.isInitialized) {
                            callEndedRecorded = true
                            val p = Prefs(app)
                            if (callAnswered) {
                                val sec = call.duration.coerceAtLeast(0)
                                p.addEvent("RING", "Chiamata risposta", String.format(java.util.Locale.ITALY, "Durata %02d:%02d", sec / 60, sec % 60))
                            } else {
                                p.addEvent("RING", "Chiamata persa", callerDisplayName(call))
                            }
                        }
                        currentCall = null
                        isOutgoingCameraCall = false
                        isUnlockOnlyCall = false
                        unlockAutoHangup = false
                        pendingDtmfs.clear()
                        flushingDtmf = false
                        stopRinging()
                        releaseCallWake()
                        cancelCallNotification()
                        if (::app.isInitialized) applyPowerProfile(Prefs(app).keepAwake)
                    }
                }
                else -> {}
            }
            notifyChanged()
        }
    }

    fun answer() {
        val call = currentCall ?: return
        val c = core ?: return
        stopRinging()
        callAnswered = true
        micOn = true
        c.isMicEnabled = true
        if (call.remoteParams?.isVideoEnabled == true) {
            val params = c.createCallParams(call) ?: return
            params.isAudioEnabled = true
            params.audioDirection = MediaDirection.SendRecv
            params.isVideoEnabled = true
            params.videoDirection = MediaDirection.RecvOnly
            val rc = call.acceptWithParams(params)
            log("answer(video) rc=$rc")
        } else {
            val rc = call.accept()
            log("answer(accept) rc=$rc")
        }
    }

    fun hangup() {
        currentCall?.terminate()
        stopRinging()
    }

    fun sendDtmf(ch: Char): String {
        val call = currentCall ?: return "nessuna chiamata"
        val c = core ?: return "core nullo"
        applyDtmfMode(c)
        val rc = call.sendDtmf(ch)
        val msg = "DTMF '$ch' (${dtmfMode.label}) rc=$rc"
        log(msg)
        return msg
    }

    fun toggleCallAudioOrMic() {
        val call = currentCall ?: return
        val c = core ?: return
        if (isOutgoingCameraCall && !cameraAudioOpen) {
            cameraAudioOpen = true
            micOn = true
            c.isMicEnabled = true
            applyAudioRoute()
            enqueueDtmf(DTMF_OPEN_AUDIO)
            notifyChanged()
            return
        }
        micOn = !micOn
        c.isMicEnabled = micOn
        notifyChanged()
    }

    fun toggleSpeaker(): Boolean {
        speakerOn = !speakerOn
        applyAudioRoute()
        notifyChanged()
        return speakerOn
    }

    fun applyAudioRoute() {
        val c = core ?: return
        val devs = c.audioDevices
        val target = if (speakerOn) {
            devs.firstOrNull { it.type == AudioDevice.Type.Speaker && it.hasCapability(AudioDevice.Capabilities.CapabilityPlay) }
        } else {
            devs.firstOrNull {
                (it.type == AudioDevice.Type.Earpiece || it.type == AudioDevice.Type.Bluetooth) &&
                    it.hasCapability(AudioDevice.Capabilities.CapabilityPlay)
            }
        }
        if (target != null) {
            c.outputAudioDevice = target
            currentCall?.outputAudioDevice = target
        }
    }

    fun setMic(enabled: Boolean) {
        micOn = enabled
        core?.isMicEnabled = enabled
        notifyChanged()
    }

    fun startRinging() {
        if (!::app.isInitialized) return
        stopRinging()
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ringtone = RingtoneManager.getRingtone(app, uri)?.apply {
                isLooping = true
                play()
            }
            val v = app.getSystemService(VibratorManager::class.java).defaultVibrator
            v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 600), 0))
            vibrator = v
        } catch (e: Exception) {
            log("suoneria: ${e.message}")
        }
    }

    fun stopRinging() {
        ringtone?.stop(); ringtone = null
        vibrator?.cancel(); vibrator = null
    }

    private fun callIntent(): PendingIntent = PendingIntent.getActivity(
        app, 0, Intent(app, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun actionIntent(action: String, req: Int): PendingIntent = PendingIntent.getBroadcast(
        app, req, Intent(app, CallActionReceiver::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun showCallNotification(call: Call) {
        val who = callerDisplayName(call)
        val n = Notification.Builder(app, CH_CALL)
            .setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(who)
            .setContentText("Qualcuno ha suonato al citofono")
            .setCategory(Notification.CATEGORY_CALL)
            .setOngoing(true)
            .setContentIntent(callIntent())
            .setFullScreenIntent(callIntent(), true)
            .addAction(Notification.Action.Builder(null, "Rispondi", actionIntent(CallActionReceiver.ACTION_ANSWER, 1)).build())
            .addAction(Notification.Action.Builder(null, "Rifiuta", actionIntent(CallActionReceiver.ACTION_HANGUP, 2)).build())
            .build()
        app.getSystemService(NotificationManager::class.java).notify(NOTIF_CALL, n)
    }

    private fun cancelCallNotification() {
        if (::app.isInitialized) app.getSystemService(NotificationManager::class.java).cancel(NOTIF_CALL)
    }

    fun launchCallScreen(simulate: Boolean = false) {
        try {
            val i = Intent(app, CallActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(CallActivity.EXTRA_SIMULATE, simulate)
            app.startActivity(i)
        } catch (e: Exception) {
            log("avvio schermata: ${e.message}")
        }
    }
}
