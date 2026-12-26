package app.citofono

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.linphone.core.RegistrationState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Schermata Home SmartBell M3:
 * - Intestazione ingresso + stato connessione + ingranaggio impostazioni.
 * - Anteprima live (avvia autoinserzione 1083/58A) con ratio 4:3 Urmet e orologio live.
 * - Tasti rapidi Apri Cancello / Apri Porta, Simula Chiamata in Arrivo ed Eventi Recenti reali.
 */
class MainActivity : Activity() {
    private lateinit var titleText: TextView
    private lateinit var statusLine: TextView
    private lateinit var setupBanner: TextView
    private lateinit var previewCard: FrameLayout
    private lateinit var previewDot: View
    private lateinit var previewStatusText: TextView
    private lateinit var previewHint: TextView
    private lateinit var clockText: TextView
    private lateinit var eventsContainer: LinearLayout

    private val main = Handler(Looper.getMainLooper())
    private val clockFmt = SimpleDateFormat("HH:mm:ss", Locale.ITALY)
    private val evTimeFmt = SimpleDateFormat("HH:mm", Locale.ITALY)
    private val onChange = { refresh() }
    private val clockTick = object : Runnable {
        override fun run() {
            clockText.text = clockFmt.format(Date())
            main.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = ScrollView(this).apply {
            setBackgroundColor(Palette.BG)
            fitsSystemWindows = true
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(16f), dp(18f), dp(28f))
        }

        // 1. Header: Nome ingresso + Stato + Ingranaggio Impostazioni
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(14f))
        }
        val headerTextCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 23f
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
        }
        statusLine = TextView(this).apply {
            textSize = 13f
            setPadding(0, dp(3f), 0, 0)
        }
        headerTextCol.addView(titleText)
        headerTextCol.addView(statusLine)

        val gearBtn = FrameLayout(this).apply {
            background = roundBox(Palette.SURFACE_ALT, dp(22f).toFloat(), Palette.BORDER, 2)
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
            addView(ImageView(context).apply {
                setImageDrawable(VectorIconDrawable(IconKind.GEAR, Color.WHITE))
            }, FrameLayout.LayoutParams(dp(22f), dp(22f), Gravity.CENTER))
        }
        headerRow.addView(headerTextCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12f) })
        headerRow.addView(gearBtn, LinearLayout.LayoutParams(dp(44f), dp(44f)))
        col.addView(headerRow)

        // Banner eventuale per primo accesso
        setupBanner = TextView(this).apply {
            text = "Configura account CallMe e permessi nelle Impostazioni →"
            setTextColor(Color.WHITE)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            background = roundBox(0xFF4A3100.toInt(), dp(14f).toFloat(), 0xFFFFB300.toInt(), 2)
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsActivity::class.java)) }
        }
        col.addView(setupBanner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(14f) })

        // 2. Card Anteprima Video Live (proporzione ottimizzata)
        previewCard = FrameLayout(this).apply {
            background = roundBox(Palette.SURFACE, dp(22f).toFloat(), Palette.BORDER, 2)
            clipToOutline = true
            setOnClickListener { onLiveCardClicked() }
        }
        previewCard.addView(EntranceBackdropView(this, showVisitor = false), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        previewCard.addView(View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(0xBF0A0E14.toInt(), 0x220A0E14, 0x550A0E14)
            )
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // Top badges dentro card video
        val cardTop = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(12f), dp(12f), 0)
        }
        val liveBadge = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundBox(0xAA0A0E14.toInt(), dp(14f).toFloat())
            setPadding(dp(9f), dp(5f), dp(11f), dp(5f))
        }
        previewDot = View(this).apply { background = roundBox(0xFF4CAF50.toInt(), dp(4f).toFloat()) }
        previewStatusText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(6f), 0, 0, 0)
        }
        liveBadge.addView(previewDot, LinearLayout.LayoutParams(dp(7f), dp(7f)))
        liveBadge.addView(previewStatusText)
        cardTop.addView(liveBadge)
        cardTop.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))

        fun smallTag(textStr: String) = TextView(this).apply {
            text = textStr
            setTextColor(Color.WHITE)
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            background = roundBox(0xAA0A0E14.toInt(), dp(10f).toFloat())
            setPadding(dp(8f), dp(4f), dp(8f), dp(4f))
        }
        val resTag = smallTag("H.264 4:3")
        clockText = smallTag(clockFmt.format(Date()))
        cardTop.addView(resTag, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6f) })
        cardTop.addView(clockText)
        previewCard.addView(cardTop, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        // Bottom overlay dentro card video
        val cardBot = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14f), 0, dp(12f), dp(12f))
        }
        previewHint = TextView(this).apply {
            text = "Tocca per vista live"
            setTextColor(Color.WHITE)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
        }
        val expandCircle = FrameLayout(this).apply {
            background = roundBox(0xCC1B2432.toInt(), dp(19f).toFloat(), 0x44FFFFFF, 2)
            setOnClickListener { onLiveCardClicked() }
            addView(ImageView(context).apply {
                setImageDrawable(VectorIconDrawable(IconKind.EXPAND, Color.WHITE))
            }, FrameLayout.LayoutParams(dp(18f), dp(18f), Gravity.CENTER))
        }
        cardBot.addView(previewHint, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        cardBot.addView(expandCircle, LinearLayout.LayoutParams(dp(38f), dp(38f)))
        previewCard.addView(cardBot, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        // Altezza card coerente con 4:3/16:10 su schermo reale
        val screenW = resources.displayMetrics.widthPixels - dp(36f)
        val previewH = (screenW * 0.60f).toInt().coerceIn(dp(185f), dp(245f))
        col.addView(previewCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, previewH).apply { bottomMargin = dp(14f) })

        // 3. Pulsanti principali affiancati: Apri Cancello | Apri Porta
        fun bigActionTile(bg: Int, border: Int, iconBg: Int, icon: IconKind, label: String, sub: String, onClick: () -> Unit): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = roundBox(bg, dp(22f).toFloat(), border, if (border != 0) 2 else 0)
                setPadding(dp(12f), dp(16f), dp(12f), dp(16f))
                setOnClickListener { onClick() }

                val badgeBox = FrameLayout(context).apply {
                    background = roundBox(iconBg, dp(13f).toFloat())
                    addView(ImageView(context).apply {
                        setImageDrawable(VectorIconDrawable(icon, Color.WHITE))
                    }, FrameLayout.LayoutParams(dp(22f), dp(22f), Gravity.CENTER))
                }
                addView(badgeBox, LinearLayout.LayoutParams(dp(44f), dp(44f)).apply { bottomMargin = dp(10f) })
                addView(TextView(context).apply {
                    text = label
                    setTextColor(Color.WHITE)
                    textSize = 15f
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                })
                addView(TextView(context).apply {
                    text = sub
                    setTextColor(0xB3FFFFFF.toInt())
                    textSize = 12f
                    gravity = Gravity.CENTER
                    setPadding(0, dp(2f), 0, 0)
                })
            }
        }

        val actionRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val gateTile = bigActionTile(Palette.BLUE, 0, 0xFF2E74E6.toInt(), IconKind.GATE, "Apri Cancello", "Carrabile") {
            val res = Engine.triggerGate()
            Toast.makeText(this, res.message, Toast.LENGTH_SHORT).show()
            refresh()
        }
        val doorTile = bigActionTile(Palette.SURFACE, Palette.BORDER, Palette.SURFACE_ALT, IconKind.KEY, "Apri Porta", "Pedonale") {
            val res = Engine.triggerDoor()
            Toast.makeText(this, res.message, Toast.LENGTH_SHORT).show()
            refresh()
        }
        actionRow.addView(gateTile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10f) })
        actionRow.addView(doorTile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        col.addView(actionRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12f) })

        // 4. Pulsante Simula Chiamata in Arrivo
        val simBtn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = roundBox(Palette.GREEN_TINT, dp(18f).toFloat(), Palette.GREEN_BORDER, 2)
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
            setOnClickListener { Engine.launchCallScreen(simulate = true) }
            addView(ImageView(context).apply {
                setImageDrawable(VectorIconDrawable(IconKind.PHONE, 0xFF5CE0A0.toInt()))
            }, LinearLayout.LayoutParams(dp(18f), dp(18f)).apply { marginEnd = dp(10f) })
            addView(TextView(context).apply {
                text = "Simula Chiamata in Arrivo"
                setTextColor(0xFF7BE8B4.toInt())
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
            })
        }
        col.addView(simBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(14f) })

        // 5. Scheda Eventi Recenti
        val eventsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBox(Palette.SURFACE, dp(22f).toFloat(), Palette.BORDER, 2)
            setPadding(dp(16f), dp(14f), dp(16f), dp(10f))
        }
        val evHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10f))
        }
        evHeader.addView(TextView(this).apply {
            text = "EVENTI RECENTI"
            setTextColor(Palette.MUTED)
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        evHeader.addView(TextView(this).apply {
            text = "Oggi"
            setTextColor(0xFF6EA8FE.toInt())
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
        })
        eventsCard.addView(evHeader)

        eventsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        eventsCard.addView(eventsContainer)
        col.addView(eventsCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        root.addView(col)
        setContentView(root)
    }

    private fun onLiveCardClicked() {
        val res = Engine.startLiveView()
        if (!res.ok) {
            Toast.makeText(this, res.message, Toast.LENGTH_LONG).show()
        }
    }

    override fun onStart() {
        super.onStart()
        Engine.listeners.add(onChange)
        if (Prefs(this).enabled) DoorbellService.start(this)
        main.removeCallbacks(clockTick)
        main.post(clockTick)
        refresh()
    }

    override fun onStop() {
        main.removeCallbacks(clockTick)
        Engine.listeners.remove(onChange)
        super.onStop()
    }

    private fun refresh() {
        val prefs = Prefs(this)
        titleText.text = prefs.entranceTitle
        setupBanner.visibility = if (prefs.hasLogin) View.GONE else View.VISIBLE

        val net = Engine.networkLabel(this)
        val power = if (prefs.keepAwake) "Sempre attivo" else "Batteria"
        when {
            !prefs.enabled -> {
                statusLine.text = "● Servizio fermo"
                statusLine.setTextColor(Palette.MUTED)
                previewDot.background = roundBox(Palette.MUTED, dp(4f).toFloat())
                previewStatusText.text = "OFFLINE"
            }
            Engine.registrationState == RegistrationState.Ok -> {
                statusLine.text = "● Online • $net • $power"
                statusLine.setTextColor(0xFF5CE0A0.toInt())
                previewDot.background = roundBox(if (prefs.hasStationMac) 0xFF4CAF50.toInt() else 0xFFFFCA28.toInt(), dp(4f).toFloat())
                previewStatusText.text = if (prefs.hasStationMac) "LIVE PRONTO" else "SOLO SU CHIAMATA"
            }
            Engine.registrationState == RegistrationState.Progress -> {
                statusLine.text = "● Connessione… • $net"
                statusLine.setTextColor(Palette.AMBER)
                previewDot.background = roundBox(Palette.AMBER, dp(4f).toFloat())
                previewStatusText.text = "CONNESSIONE…"
            }
            else -> {
                statusLine.text = "● ${Engine.registration} • $net"
                statusLine.setTextColor(0xFFEF5350.toInt())
                previewDot.background = roundBox(0xFFEF5350.toInt(), dp(4f).toFloat())
                previewStatusText.text = "DISCONNESSO"
            }
        }

        previewHint.text = if (Engine.currentCall != null) {
            "Chiamata in corso — tocca per aprire"
        } else if (prefs.hasStationMac) {
            "Tocca per vista live (1083/58A)"
        } else {
            "Tocca per vista live (richiede 1083/58A)"
        }

        renderEvents(prefs.recentEvents(4))
    }

    private fun renderEvents(events: List<DoorbellEvent>) {
        eventsContainer.removeAllViews()
        if (events.isEmpty()) {
            eventsContainer.addView(TextView(this).apply {
                text = "Nessuna chiamata o apertura registrata."
                setTextColor(Palette.MUTED)
                textSize = 13f
                setPadding(0, dp(4f), 0, dp(10f))
            })
            return
        }
        events.forEach { ev ->
            val (bgTint, iconTint, iconKind) = when (ev.type) {
                "GATE" -> Triple(0xFF152946.toInt(), 0xFF6EA8FE.toInt(), IconKind.GATE)
                "DOOR" -> Triple(0xFF143138.toInt(), 0xFF4DD0E1.toInt(), IconKind.KEY)
                "CAMERA" -> Triple(0xFF1A2A42.toInt(), 0xFF82B1FF.toInt(), IconKind.CAMERA)
                else -> if (ev.title.contains("risposta", true)) {
                    Triple(0xFF123628.toInt(), 0xFF5CE0A0.toInt(), IconKind.CAMERA)
                } else {
                    Triple(0xFF332610.toInt(), 0xFFFFCA28.toInt(), IconKind.EVENT_RING)
                }
            }

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6f), 0, dp(8f))
            }
            val iconCircle = FrameLayout(this).apply {
                background = roundBox(bgTint, dp(12f).toFloat())
                addView(ImageView(context).apply {
                    setImageDrawable(VectorIconDrawable(iconKind, iconTint))
                }, FrameLayout.LayoutParams(dp(18f), dp(18f), Gravity.CENTER))
            }
            row.addView(iconCircle, LinearLayout.LayoutParams(dp(38f), dp(38f)).apply { marginEnd = dp(12f) })

            val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            textCol.addView(TextView(this).apply {
                text = ev.title
                setTextColor(Color.WHITE)
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                maxLines = 1
            })
            textCol.addView(TextView(this).apply {
                text = ev.detail
                setTextColor(Palette.MUTED)
                textSize = 12f
                maxLines = 1
            })
            row.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            row.addView(TextView(this).apply {
                text = evTimeFmt.format(Date(ev.timeMs))
                setTextColor(Palette.MUTED)
                textSize = 12f
            })
            eventsContainer.addView(row)
        }
    }
}
