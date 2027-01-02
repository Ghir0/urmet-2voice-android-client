package app.citofono

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import org.linphone.core.RegistrationState

/** Schermata impostazioni: account Urmet, moduli 1083/58A, permessi, opzione tablet e log tecnici. */
class SettingsActivity : Activity() {
    private lateinit var email: EditText
    private lateinit var pass: EditText
    private lateinit var entranceInput: EditText
    private lateinit var macInput: EditText
    private lateinit var stationStatus: TextView
    private lateinit var badge: TextView
    private lateinit var checks: TextView
    private lateinit var fixPermsBtn: Button
    private lateinit var fixBatteryBtn: Button
    private lateinit var fixFullscreenBtn: Button
    private lateinit var dtmfBtn: Button
    private lateinit var tabletSwitch: Switch
    private lateinit var fullscreenSwitch: Switch
    private lateinit var logToggleBtn: Button
    private lateinit var log: TextView
    private var showLogs = false
    private val onChange = { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Prefs(this)

        fun card(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(16f), dp(18f), dp(16f))
            background = roundBox(Palette.SURFACE, dp(20f).toFloat(), Palette.BORDER, 2)
        }

        fun gap(view: View, bottomDp: Float = 14f) {
            (view.layoutParams as? LinearLayout.LayoutParams)?.bottomMargin = dp(bottomDp)
        }

        fun pill(t: String, bg: Int, f: () -> Unit) = Button(this).apply {
            text = t
            setTextColor(Color.WHITE)
            isAllCaps = false
            textSize = 14f
            background = roundBox(bg, dp(16f).toFloat())
            setOnClickListener { f() }
        }

        fun input(hintText: String, value: String, password: Boolean = false) = EditText(this).apply {
            hint = hintText
            setText(value)
            setTextColor(Color.WHITE)
            setHintTextColor(Palette.MUTED)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            background = roundBox(Palette.BG, dp(14f).toFloat(), Palette.BORDER, 2)
            inputType = if (password) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            } else {
                InputType.TYPE_CLASS_TEXT
            }
        }

        val root = ScrollView(this).apply {
            setBackgroundColor(Palette.BG)
            fitsSystemWindows = true
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(18f), dp(18f), dp(32f))
        }

        // Top bar con tasto indietro
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(16f))
        }
        val backBtn = FrameLayout(this).apply {
            background = roundBox(Palette.SURFACE, dp(21f).toFloat(), Palette.BORDER, 2)
            setOnClickListener { finish() }
            addView(ImageView(context).apply {
                setImageDrawable(VectorIconDrawable(IconKind.BACK, Color.WHITE))
            }, FrameLayout.LayoutParams(dp(20f), dp(20f), Gravity.CENTER))
        }
        topBar.addView(backBtn, LinearLayout.LayoutParams(dp(42f), dp(42f)).apply { marginEnd = dp(12f) })
        topBar.addView(TextView(this).apply {
            text = "Impostazioni"
            setTextColor(Color.WHITE)
            textSize = 23f
            setTypeface(null, Typeface.BOLD)
        })
        col.addView(topBar)

        badge = TextView(this).apply {
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
        }
        col.addView(badge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        gap(badge)

        // Scheda Modulo 1083/58A e Nome Ingresso
        val stationCard = card()
        stationCard.addView(TextView(this).apply {
            text = "Impianto e modulo 1083/58A"
            setTextColor(Palette.SOFT)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(8f))
        })
        stationStatus = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding(0, 0, 0, dp(10f))
        }
        stationCard.addView(stationStatus)

        entranceInput = input("Nome ingresso (es. Ingresso Principale)", prefs.customEntranceName)
        macInput = input("MAC 1083/58A (es. 00:1E:E0:XX:XX:XX, opzionale)", prefs.stationMac)
        stationCard.addView(entranceInput, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10f) })
        stationCard.addView(macInput, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12f) })

        val stBtnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val saveStationBtn = pill("Salva nome/MAC", Palette.BLUE) {
            prefs.customEntranceName = entranceInput.text.toString().trim()
            val rawMac = macInput.text.toString().trim()
            if (rawMac.isEmpty()) {
                prefs.stationMac = ""
                prefs.stationMacManual = false
                Toast.makeText(this, "Impostazioni ingresso salvate", Toast.LENGTH_SHORT).show()
            } else {
                val norm = normalizeMac(rawMac)
                if (norm.isEmpty()) {
                    Toast.makeText(this, "Formato MAC non valido (servono 12 cifre hex)", Toast.LENGTH_SHORT).show()
                } else {
                    prefs.stationMac = norm
                    prefs.stationMacManual = true
                    macInput.setText(norm)
                    Toast.makeText(this, "MAC 1083/58A salvato", Toast.LENGTH_SHORT).show()
                }
            }
            refresh()
        }
        val discoverBtn = pill("Cerca 1083/58A", 0xFF253042.toInt()) {
            val sent = Engine.discoverStation()
            Toast.makeText(
                this,
                if (sent) "Richiesta inviata al server Urmet…" else "Connessione SIP non attiva",
                Toast.LENGTH_SHORT
            ).show()
        }
        stBtnRow.addView(saveStationBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8f) })
        stBtnRow.addView(discoverBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        stationCard.addView(stBtnRow)
        col.addView(stationCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        gap(stationCard)

        // Scheda Opzioni Video e Dispositivo
        val optCard = card()
        optCard.addView(TextView(this).apply {
            text = "Opzioni chiamata e schermo"
            setTextColor(Palette.SOFT)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(10f))
        })
        tabletSwitch = Switch(this).apply {
            text = "Modalità tablet a muro (sempre sveglio)"
            setTextColor(Color.WHITE)
            textSize = 14f
            isChecked = prefs.keepAwake
            setOnCheckedChangeListener { _, checked ->
                prefs.keepAwake = checked
                if (prefs.enabled) DoorbellService.start(this@SettingsActivity) else Engine.applyPowerProfile(checked)
            }
        }
        optCard.addView(tabletSwitch, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10f) })

        fullscreenSwitch = Switch(this).apply {
            text = "Video a schermo pieno (taglia lati, no bande)"
            setTextColor(Color.WHITE)
            textSize = 14f
            isChecked = prefs.fullScreenVideo
            setOnCheckedChangeListener { _, checked -> prefs.fullScreenVideo = checked }
        }
        optCard.addView(fullscreenSwitch, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12f) })

        val savedDtmf = runCatching { DtmfMode.valueOf(prefs.dtmfModeName) }.getOrDefault(DtmfMode.RFC2833)
        dtmfBtn = pill("Segnale apertura (DTMF): ${savedDtmf.label}", 0xFF253042.toInt()) {
            val m = Engine.cycleDtmfMode(this)
            dtmfBtn.text = "Segnale apertura (DTMF): ${m.label}"
        }
        optCard.addView(dtmfBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        col.addView(optCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        gap(optCard)

        // Scheda Permessi
        val permCard = card()
        permCard.addView(TextView(this).apply {
            text = "Requisiti di sistema"
            setTextColor(Palette.SOFT)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(8f))
        })
        checks = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            setLineSpacing(8f, 1f)
        }
        permCard.addView(checks)
        fixPermsBtn = pill("Consenti microfono e notifiche", 0xFFEF6C00.toInt()) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        fixBatteryBtn = pill("Escludi dal risparmio batteria", 0xFFEF6C00.toInt()) {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
        fixFullscreenBtn = pill("Consenti schermo intero da blocco", 0xFFEF6C00.toInt()) {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
        }
        listOf(fixPermsBtn, fixBatteryBtn, fixFullscreenBtn).forEach {
            permCard.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10f) })
        }
        col.addView(permCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        gap(permCard)

        // Scheda Account Urmet CallMe
        val accCard = card()
        accCard.addView(TextView(this).apply {
            text = "Account Urmet CallMe"
            setTextColor(Palette.SOFT)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(10f))
        })
        email = input("Email account CallMe", prefs.email).apply {
            inputType = InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS or InputType.TYPE_CLASS_TEXT
        }
        pass = input("Password", prefs.password, password = true)
        accCard.addView(email, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10f) })
        accCard.addView(pass, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12f) })

        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val startBtn = pill("Salva e avvia", Palette.GREEN) {
            prefs.email = email.text.toString().trim()
            prefs.password = pass.text.toString().trim()
            prefs.clearSip()
            prefs.enabled = true
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS), 1)
            DoorbellService.stop(this@SettingsActivity)
            Engine.log("riavvio con nuove credenziali")
            DoorbellService.start(this@SettingsActivity)
        }
        val reconnectBtn = pill("Riconnetti", Palette.BLUE) {
            if (prefs.enabled) Engine.ensureConnected()
        }
        val stopBtn = pill("Ferma", 0xFF37474F.toInt()) {
            prefs.enabled = false
            DoorbellService.stop(this@SettingsActivity)
        }
        btnRow.addView(startBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8f) })
        btnRow.addView(reconnectBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8f) })
        btnRow.addView(stopBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.7f))
        accCard.addView(btnRow)
        col.addView(accCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        gap(accCard)

        logToggleBtn = pill("Mostra dettagli tecnici", 0xFF1A2230.toInt()) {
            showLogs = !showLogs
            log.visibility = if (showLogs) View.VISIBLE else View.GONE
            logToggleBtn.text = if (showLogs) "Nascondi dettagli tecnici" else "Mostra dettagli tecnici"
            if (showLogs) log.text = Engine.logText()
        }
        col.addView(logToggleBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10f) })

        log = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Palette.SOFT)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            background = roundBox(Palette.SURFACE, dp(14f).toFloat(), Palette.BORDER, 2)
            visibility = View.GONE
        }
        col.addView(log, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        root.addView(col)
        setContentView(root)
    }

    override fun onStart() {
        super.onStart()
        Engine.listeners.add(onChange)
        refresh()
    }

    override fun onStop() {
        Engine.listeners.remove(onChange)
        super.onStop()
    }

    private fun refresh() {
        val prefs = Prefs(this)
        val nm = getSystemService(NotificationManager::class.java)
        val pm = getSystemService(PowerManager::class.java)

        val micOk = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val notifOk = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val batOk = pm.isIgnoringBatteryOptimizations(packageName)
        val fsOk = nm.canUseFullScreenIntent()

        val (badgeText, badgeColor) = when {
            !prefs.enabled -> "● Servizio fermo" to 0xFF37474F.toInt()
            Engine.registrationState == RegistrationState.Ok -> "● Connesso — pronto a ricevere (${Engine.networkLabel(this)})" to 0xFF1B5E20.toInt()
            Engine.registrationState == RegistrationState.Progress -> "● Connessione al citofono in corso…" to 0xFF7A5600.toInt()
            Engine.registrationState == RegistrationState.Failed -> "● ${Engine.registration}" to 0xFF8E1B1B.toInt()
            else -> "● Avvio servizio…" to 0xFF37474F.toInt()
        }
        badge.text = badgeText
        badge.setTextColor(Color.WHITE)
        badge.background = roundBox(badgeColor, dp(14f).toFloat())

        stationStatus.text = if (prefs.hasStationMac) {
            "Modulo 1083/58A attivo: ${prefs.stationMac}" +
                if (prefs.stationName.isNotBlank()) " (${prefs.stationName})" else ""
        } else {
            "Nessun modulo 1083/58A ancora rilevato. Attivo per ricezione chiamate (1083/58); appena installi il 1083/58A verrà agganciato in automatico."
        }
        if (!macInput.hasFocus() && macInput.text.toString() != prefs.stationMac) macInput.setText(prefs.stationMac)

        fun mark(ok: Boolean, name: String) = if (ok) "✓ $name" else "✗ $name (da abilitare)"
        checks.text = listOf(
            mark(micOk, "Microfono"),
            mark(notifOk, "Notifiche"),
            mark(batOk, "Batteria senza restrizioni"),
            mark(fsOk, "Schermo intero da blocco")
        ).joinToString("\n")

        fixPermsBtn.visibility = if (micOk && notifOk) View.GONE else View.VISIBLE
        fixBatteryBtn.visibility = if (batOk) View.GONE else View.VISIBLE
        fixFullscreenBtn.visibility = if (fsOk) View.GONE else View.VISIBLE

        val modeLabel = if (Engine.core != null) Engine.dtmfMode.label
        else runCatching { DtmfMode.valueOf(prefs.dtmfModeName) }.getOrDefault(DtmfMode.RFC2833).label
        dtmfBtn.text = "Segnale apertura (DTMF): $modeLabel"
        if (log.visibility == View.VISIBLE) log.text = Engine.logText()
    }
}
