package app.citofono

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.linphone.core.Call

/**
 * Schermata chiamata / vista live M3:
 * - Video adattato al ratio reale del flusso Urmet (default Adatta 4:3 senza tagli, opzionale Pieno senza deformazioni).
 * - Dock inferiore flottante con Apri Cancello e Apri Porta disponibili sia allo squillo che in chiamata/vista live.
 */
class CallActivity : Activity() {
    companion object {
        const val EXTRA_SIMULATE = "simulate"
    }

    private lateinit var videoStage: FrameLayout
    private lateinit var backdrop: EntranceBackdropView
    private lateinit var video: TextureView
    private lateinit var headerBox: LinearLayout
    private lateinit var livePillDot: View
    private lateinit var livePillText: TextView
    private lateinit var ratioBtn: LinearLayout
    private lateinit var ratioIcon: ImageView
    private lateinit var ratioText: TextView
    private lateinit var headlineText: TextView
    private lateinit var subText: TextView

    private lateinit var bottomArea: LinearLayout
    private lateinit var utilChips: LinearLayout
    private lateinit var speakerChip: LinearLayout
    private lateinit var speakerChipIcon: ImageView
    private lateinit var speakerChipText: TextView
    private lateinit var camChip: LinearLayout

    private lateinit var dock: LinearLayout
    private lateinit var gateBtn: CircleActionButton
    private lateinit var doorBtn: CircleActionButton
    private lateinit var midBtn: CircleActionButton
    private lateinit var rightBtn: CircleActionButton

    private var simMode = false
    private var simRinging = true
    private var simAnsweredAt = 0L
    private var simMicOn = true
    private var simSpeakerOn = true
    private var fullScreenCrop = false
    private var hasRealFrame = false
    private var lastVideoRatio = 4f / 3f

    private val main = Handler(Looper.getMainLooper())
    private val onChange = { refresh() }
    private val ticker = object : Runnable {
        override fun run() {
            refresh()
            main.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        getSystemService(KeyguardManager::class.java).requestDismissKeyguard(this, null)

        fullScreenCrop = Prefs(this).fullScreenVideo
        simMode = intent.getBooleanExtra(EXTRA_SIMULATE, false) && Engine.currentCall == null

        val root = FrameLayout(this).apply {
            setBackgroundColor(Palette.BG)
        }

        // Layer 1: palco video + sfondo fallback vettoriale
        videoStage = FrameLayout(this).apply {
            setBackgroundColor(Palette.BG)
        }
        backdrop = EntranceBackdropView(this, showVisitor = simMode)
        videoStage.addView(backdrop, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        video = TextureView(this)
        videoStage.addView(video, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        root.addView(videoStage, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Sfumature top e bottom per leggibilità overlay
        val topScrim = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xCC0A0E14.toInt(), 0x550A0E14, 0x000A0E14)
            )
        }
        root.addView(topScrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(220f), Gravity.TOP))

        val botScrim = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(0xE60A0E14.toInt(), 0x880A0E14.toInt(), 0x000A0E14)
            )
        }
        root.addView(botScrim, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(250f), Gravity.BOTTOM))

        // Layer 2: header flottante (pillola stato + titolo + toggle 4:3/Pieno)
        headerBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            fitsSystemWindows = true
            setPadding(dp(16f), dp(14f), dp(16f), dp(12f))
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val leftSpacer = View(this)
        topRow.addView(leftSpacer, LinearLayout.LayoutParams(dp(56f), dp(1f)))

        val pillHolder = FrameLayout(this)
        val livePill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBox(0x99121822.toInt(), dp(20f).toFloat(), 0x33FFFFFF, 2)
            setPadding(dp(12f), dp(6f), dp(14f), dp(6f))
        }
        livePillDot = View(this).apply {
            background = roundBox(0xFFE53935.toInt(), dp(4f).toFloat())
        }
        livePillText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(7f), 0, 0, 0)
        }
        livePill.addView(livePillDot, LinearLayout.LayoutParams(dp(8f), dp(8f)))
        livePill.addView(livePillText)
        pillHolder.addView(livePill, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        topRow.addView(pillHolder, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8f) })

        ratioBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBox(0x99121822.toInt(), dp(18f).toFloat(), 0x33FFFFFF, 2)
            setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
            setOnClickListener {
                fullScreenCrop = !fullScreenCrop
                Prefs(this@CallActivity).fullScreenVideo = fullScreenCrop
                updateRatioChip()
                updateVideoBounds()
            }
        }
        ratioIcon = ImageView(this)
        ratioText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(5f), 0, 0, 0)
        }
        ratioBtn.addView(ratioIcon, LinearLayout.LayoutParams(dp(15f), dp(15f)))
        ratioBtn.addView(ratioText)
        topRow.addView(ratioBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        headerBox.addView(topRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        headlineText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 27f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, dp(12f), 0, 0)
        }
        subText = TextView(this).apply {
            setTextColor(Palette.SOFT)
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(0, dp(4f), 0, 0)
        }
        headerBox.addView(headlineText)
        headerBox.addView(subText)
        root.addView(headerBox, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        // Layer 3: chip secondarie + dock flottante inferiore
        bottomArea = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            fitsSystemWindows = true
            setPadding(dp(16f), 0, dp(16f), dp(22f))
        }

        utilChips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(12f))
        }
        speakerChip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBox(0xCC1B2432.toInt(), dp(20f).toFloat(), 0x33FFFFFF, 2)
            setPadding(dp(14f), dp(8f), dp(16f), dp(8f))
            setOnClickListener {
                if (simMode) {
                    simSpeakerOn = !simSpeakerOn
                } else {
                    Engine.toggleSpeaker()
                }
                refresh()
            }
        }
        speakerChipIcon = ImageView(this)
        speakerChipText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(7f), 0, 0, 0)
        }
        speakerChip.addView(speakerChipIcon, LinearLayout.LayoutParams(dp(16f), dp(16f)))
        speakerChip.addView(speakerChipText)

        camChip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBox(0xCC1B2432.toInt(), dp(20f).toFloat(), 0x33FFFFFF, 2)
            setPadding(dp(14f), dp(8f), dp(16f), dp(8f))
            setOnClickListener {
                if (simMode) {
                    toast("Simulazione: cambio telecamera")
                } else {
                    Engine.sendDtmf(Engine.DTMF_NEXT_CAMERA)
                    toast("Cambio telecamera inviato")
                }
            }
        }
        val camIcon = ImageView(this).apply { setImageDrawable(VectorIconDrawable(IconKind.CAMERA, Color.WHITE)) }
        val camLbl = TextView(this).apply {
            text = "Altra cam"
            setTextColor(Color.WHITE)
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(7f), 0, 0, 0)
        }
        camChip.addView(camIcon, LinearLayout.LayoutParams(dp(16f), dp(16f)))
        camChip.addView(camLbl)

        utilChips.addView(speakerChip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(10f) })
        utilChips.addView(camChip)
        bottomArea.addView(utilChips)

        dock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = roundBox(0xD9161E29.toInt(), dp(32f).toFloat(), 0x38FFFFFF, 2)
            setPadding(dp(14f), dp(16f), dp(14f), dp(16f))
        }

        gateBtn = CircleActionButton(this, IconKind.GATE, Palette.BLUE, "Cancello") { onGateClicked() }
        doorBtn = CircleActionButton(this, IconKind.KEY, 0xFF2B3544.toInt(), "Porta") { onDoorClicked() }
        midBtn = CircleActionButton(this, IconKind.HANGUP, Palette.RED, "Rifiuta") { onMidClicked() }
        rightBtn = CircleActionButton(this, IconKind.PHONE, Palette.GREEN, "Rispondi") { onRightClicked() }

        listOf(gateBtn, doorBtn, midBtn, rightBtn).forEach {
            dock.addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        bottomArea.addView(dock, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(bottomArea, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateVideoBounds() }
        setContentView(root)

        video.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) {
                Engine.core?.nativeVideoWindowId = video
                updateVideoBounds()
            }
            override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean {
                if (Engine.core?.nativeVideoWindowId === video) Engine.core?.nativeVideoWindowId = null
                return true
            }
            override fun onSurfaceTextureUpdated(s: SurfaceTexture) {
                if (!hasRealFrame) {
                    hasRealFrame = true
                    backdrop.visibility = View.GONE
                    updateVideoBounds()
                }
            }
        }

        updateRatioChip()
        if (simMode) Engine.startRinging()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (Engine.currentCall != null) {
            simMode = false
            simRinging = false
        } else if (intent.getBooleanExtra(EXTRA_SIMULATE, false)) {
            simMode = true
            simRinging = true
            simMicOn = true
            hasRealFrame = false
            Engine.startRinging()
        }
        refresh()
    }

    override fun onStart() {
        super.onStart()
        Engine.listeners.add(onChange)
        if (Engine.core != null && video.isAvailable) Engine.core?.nativeVideoWindowId = video
        main.removeCallbacks(ticker)
        main.post(ticker)
        refresh()
    }

    override fun onResume() {
        super.onResume()
        if (Engine.core != null && video.isAvailable) Engine.core?.nativeVideoWindowId = video
        updateVideoBounds()
    }

    override fun onStop() {
        main.removeCallbacks(ticker)
        Engine.listeners.remove(onChange)
        if (simMode) Engine.stopRinging()
        super.onStop()
    }

    private fun onGateClicked() {
        if (simMode) {
            Prefs(this).addEvent("GATE", "Cancello aperto (test)", "Simulazione")
            toast("Simulazione: comando Apri Cancello inviato")
            return
        }
        toast(Engine.triggerGate().message)
    }

    private fun onDoorClicked() {
        if (simMode) {
            Prefs(this).addEvent("DOOR", "Porta aperta (test)", "Simulazione")
            toast("Simulazione: comando Apri Porta inviato")
            return
        }
        toast(Engine.triggerDoor().message)
    }

    private fun onMidClicked() {
        if (simMode) {
            if (simRinging) {
                Engine.stopRinging()
                Prefs(this).addEvent("RING", "Chiamata simulata rifiutata", Prefs(this).entranceTitle)
                finish()
            } else {
                simMicOn = !simMicOn
                refresh()
            }
            return
        }
        val st = Engine.currentCall?.state
        val ringing = st == Call.State.IncomingReceived || st == Call.State.IncomingEarlyMedia
        if (ringing) {
            Engine.hangup()
        } else {
            Engine.toggleCallAudioOrMic()
            refresh()
        }
    }

    private fun onRightClicked() {
        if (simMode) {
            if (simRinging) {
                Engine.stopRinging()
                simRinging = false
                simAnsweredAt = System.currentTimeMillis()
                refresh()
            } else {
                val sec = ((System.currentTimeMillis() - simAnsweredAt) / 1000L).coerceAtLeast(0)
                Prefs(this).addEvent("RING", "Chiamata simulata risposta", String.format(java.util.Locale.ITALY, "Durata %02d:%02d", sec / 60, sec % 60))
                finish()
            }
            return
        }
        val st = Engine.currentCall?.state
        val ringing = st == Call.State.IncomingReceived || st == Call.State.IncomingEarlyMedia
        if (ringing) Engine.answer() else Engine.hangup()
    }

    private fun updateRatioChip() {
        ratioIcon.setImageDrawable(VectorIconDrawable(if (fullScreenCrop) IconKind.RATIO_FILL else IconKind.RATIO_FIT, Color.WHITE))
        ratioText.text = if (fullScreenCrop) "Pieno" else "4:3"
    }

    /** Posiziona il TextureView mantenendo sempre le proporzioni reali Urmet senza deformare. */
    private fun updateVideoBounds() {
        val sw = videoStage.width
        val sh = videoStage.height
        if (sw <= 0 || sh <= 0) return

        val def = Engine.currentCall?.currentParams?.receivedVideoDefinition
        if (def != null && !def.isUndefined && def.width > 0 && def.height > 0) {
            lastVideoRatio = def.width.toFloat() / def.height.toFloat()
        }

        val lp = video.layoutParams as? FrameLayout.LayoutParams ?: return
        if (fullScreenCrop) {
            // Schermo pieno proporzionale: copre l'area senza stirare
            val stageRatio = sw.toFloat() / sh.toFloat()
            val targetW: Int
            val targetH: Int
            if (stageRatio > lastVideoRatio) {
                targetW = sw
                targetH = (sw / lastVideoRatio).toInt().coerceAtLeast(1)
            } else {
                targetH = sh
                targetW = (sh * lastVideoRatio).toInt().coerceAtLeast(1)
            }
            if (lp.width != targetW || lp.height != targetH || lp.topMargin != 0 || lp.gravity != Gravity.CENTER) {
                lp.width = targetW
                lp.height = targetH
                lp.topMargin = 0
                lp.gravity = Gravity.CENTER
                video.layoutParams = lp
            }
        } else {
            // Ottimizzato Urmet 4:3: centrato nello spazio libero tra header e dock inferiore
            val topUsed = headerBox.bottom.takeIf { it > 0 } ?: dp(140f)
            val botUsed = if (bottomArea.top > 0) (sh - bottomArea.top) else dp(190f)
            val availH = (sh - topUsed - botUsed).coerceAtLeast(dp(160f))
            val availRatio = sw.toFloat() / availH.toFloat()

            val targetW: Int
            val targetH: Int
            if (availRatio > lastVideoRatio) {
                targetH = availH
                targetW = (availH * lastVideoRatio).toInt().coerceAtLeast(1)
            } else {
                targetW = sw
                targetH = (sw / lastVideoRatio).toInt().coerceAtLeast(1)
            }
            val desiredTop = topUsed + (availH - targetH) / 2
            if (lp.width != targetW || lp.height != targetH || lp.topMargin != desiredTop || lp.gravity != (Gravity.TOP or Gravity.CENTER_HORIZONTAL)) {
                lp.width = targetW
                lp.height = targetH
                lp.topMargin = desiredTop
                lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                video.layoutParams = lp
            }
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun refresh() {
        val prefs = Prefs(this)
        if (simMode) {
            backdrop.showVisitor = true
            backdrop.visibility = View.VISIBLE
            video.visibility = View.GONE
            livePillDot.background = roundBox(Palette.AMBER, dp(4f).toFloat())
            livePillText.text = "SIMULAZIONE • ${prefs.entranceTitle.uppercase()}"
            if (simRinging) {
                headlineText.text = "Chiamata in arrivo..."
                subText.text = "Sta suonando"
                subText.setTextColor(Palette.SOFT)
                utilChips.visibility = View.GONE
                gateBtn.update(IconKind.GATE, Palette.BLUE, "Cancello")
                doorBtn.update(IconKind.KEY, 0xFF2B3544.toInt(), "Porta")
                midBtn.update(IconKind.HANGUP, Palette.RED, "Rifiuta")
                rightBtn.update(IconKind.PHONE, Palette.GREEN, "Rispondi")
            } else {
                val sec = ((System.currentTimeMillis() - simAnsweredAt) / 1000L).coerceAtLeast(0)
                headlineText.text = prefs.entranceTitle
                subText.text = String.format(java.util.Locale.ITALY, "In chiamata • %02d:%02d", sec / 60, sec % 60)
                subText.setTextColor(0xFF66BB6A.toInt())
                utilChips.visibility = View.VISIBLE
                speakerChipIcon.setImageDrawable(VectorIconDrawable(if (simSpeakerOn) IconKind.SPEAKER else IconKind.SPEAKER_OFF, Color.WHITE))
                speakerChipText.text = if (simSpeakerOn) "Vivavoce" else "Capsula"
                gateBtn.update(IconKind.GATE, Palette.BLUE, "Cancello")
                doorBtn.update(IconKind.KEY, 0xFF2B3544.toInt(), "Porta")
                midBtn.update(if (simMicOn) IconKind.MIC else IconKind.MIC_OFF, if (simMicOn) 0xFF2B3544.toInt() else 0xFF6D4C00.toInt(), if (simMicOn) "Muto" else "Audio off")
                rightBtn.update(IconKind.HANGUP, Palette.RED, "Chiudi")
            }
            return
        }

        val call = Engine.currentCall
        if (call == null) { finish(); return }
        video.visibility = View.VISIBLE
        backdrop.showVisitor = false
        backdrop.visibility = if (hasRealFrame) View.GONE else View.VISIBLE

        if (Engine.core != null && video.isAvailable && Engine.core?.nativeVideoWindowId !== video) {
            Engine.core?.nativeVideoWindowId = video
        }

        val st = call.state
        val ringing = st == Call.State.IncomingReceived || st == Call.State.IncomingEarlyMedia
        val live = st == Call.State.Connected || st == Call.State.StreamsRunning || st == Call.State.Resuming || st == Call.State.UpdatedByRemote

        val who = Engine.callerDisplayName(call)
        livePillDot.background = roundBox(if (live) 0xFFE53935.toInt() else Palette.AMBER, dp(4f).toFloat())
        livePillText.text = "LIVE • ${who.uppercase()}"

        when {
            ringing -> {
                headlineText.text = "Chiamata in arrivo..."
                subText.text = "Sta suonando"
                subText.setTextColor(Palette.AMBER)
                utilChips.visibility = View.GONE
                gateBtn.update(IconKind.GATE, Palette.BLUE, "Cancello", true)
                doorBtn.update(IconKind.KEY, 0xFF2B3544.toInt(), "Porta", true)
                midBtn.update(IconKind.HANGUP, Palette.RED, "Rifiuta", true)
                rightBtn.update(IconKind.PHONE, Palette.GREEN, "Rispondi", true)
            }
            else -> {
                val sec = call.duration.coerceAtLeast(0)
                val timeStr = String.format(java.util.Locale.ITALY, "%02d:%02d", sec / 60, sec % 60)
                headlineText.text = if (Engine.isOutgoingCameraCall) "Vista Live" else who
                subText.text = when {
                    !live -> "Connessione video…"
                    Engine.isOutgoingCameraCall && !Engine.cameraAudioOpen -> "$timeStr • Audio chiuso"
                    else -> "$timeStr • Audio attivo"
                }
                subText.setTextColor(if (live) 0xFF66BB6A.toInt() else Palette.SOFT)
                utilChips.visibility = if (live) View.VISIBLE else View.GONE
                speakerChipIcon.setImageDrawable(VectorIconDrawable(if (Engine.speakerOn) IconKind.SPEAKER else IconKind.SPEAKER_OFF, Color.WHITE))
                speakerChipText.text = if (Engine.speakerOn) "Vivavoce" else "Capsula"

                gateBtn.update(IconKind.GATE, Palette.BLUE, "Cancello", live)
                doorBtn.update(IconKind.KEY, 0xFF2B3544.toInt(), "Porta", live)
                if (Engine.isOutgoingCameraCall && !Engine.cameraAudioOpen) {
                    midBtn.update(IconKind.MIC_OFF, 0xFF394457.toInt(), "Apri audio", live)
                } else {
                    midBtn.update(
                        if (Engine.micOn) IconKind.MIC else IconKind.MIC_OFF,
                        if (Engine.micOn) 0xFF2B3544.toInt() else 0xFF6D4C00.toInt(),
                        if (Engine.micOn) "Muto" else "Audio off",
                        live
                    )
                }
                rightBtn.update(IconKind.HANGUP, Palette.RED, "Chiudi", true)
            }
        }
        if (call.currentParams.isVideoEnabled) updateVideoBounds()
    }
}
