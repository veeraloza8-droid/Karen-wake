package com.karenwake.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    companion object {
        const val EXTRA_START_FROM_TILE = "com.karenwake.app.START_FROM_TILE"
    }

    private val requestCode = 41
    private lateinit var statusTitle: TextView
    private lateinit var statusDetail: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            refreshStatus()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF10131D.toInt()
        window.navigationBarColor = 0xFF10131D.toInt()
        window.decorView.systemUiVisibility = 0
        buildScreen()
        if (intent.getBooleanExtra(EXTRA_START_FROM_TILE, false)) {
            requestPermissionsAndStart()
        }
    }

    override fun onResume() {
        super.onResume()
        handler.post(refresh)
    }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        super.onPause()
    }

    private fun buildScreen() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(24), dp(22), dp(28))
            setBackgroundColor(0xFF10131D.toInt())
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.addView(page)

        val brand = TextView(this).apply {
            text = "KAREN WAKE"
            textSize = 13f
            letterSpacing = 0.22f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF9B8CFF.toInt())
        }
        page.addView(brand)

        val title = TextView(this).apply {
            text = "Your voice.\nYour shortcut."
            textSize = 34f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(0xFFF5F3FF.toInt())
            setPadding(0, dp(18), 0, dp(8))
        }
        page.addView(title)

        val subtitle = TextView(this).apply {
            text = "Say “Hey Karen” to open your phone’s voice assistant."
            textSize = 15f
            setTextColor(0xFFAAAFC0.toInt())
        }
        page.addView(subtitle)

        val statusCard = card()
        statusCard.setPadding(dp(18), dp(18), dp(18), dp(18))
        statusTitle = TextView(this).apply {
            text = "●  NOT LISTENING"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFFFFC46B.toInt())
        }
        statusDetail = TextView(this).apply {
            text = "Start listening to activate Karen."
            textSize = 14f
            setTextColor(0xFFD0D3DF.toInt())
            setPadding(0, dp(10), 0, 0)
        }
        statusCard.addView(statusTitle)
        statusCard.addView(statusDetail)
        val statusParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        statusParams.topMargin = dp(28)
        page.addView(statusCard, statusParams)

        val start = button("START LISTENING", 0xFF9B8CFF.toInt(), 0xFF171426.toInt()) {
            requestPermissionsAndStart()
        }
        val startParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54))
        startParams.topMargin = dp(18)
        page.addView(start, startParams)

        val stop = button("STOP LISTENING", 0xFF292D3B.toInt(), 0xFFF1F0F8.toInt()) {
            stopService(Intent(this, WakeListenerService::class.java))
            refreshStatus()
        }
        val stopParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50))
        stopParams.topMargin = dp(10)
        page.addView(stop, stopParams)

        val modelCard = card()
        modelCard.setPadding(dp(16), dp(16), dp(16), dp(16))
        addLabel(modelCard, "SPEECH RECOGNITION", 0xFF9B8CFF.toInt())
        addBody(modelCard, "Indian English · Offline model · About 36 MB")
        addBody(modelCard, "Your voice is processed on this phone. The model downloads once, the first time you start listening.")
        val modelParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        modelParams.topMargin = dp(22)
        page.addView(modelCard, modelParams)

        val helpCard = card()
        helpCard.setPadding(dp(16), dp(16), dp(16), dp(16))
        addLabel(helpCard, "QUICK SETTINGS TILE", 0xFF9B8CFF.toInt())
        addBody(helpCard, "Add Karen to the panel with Wi-Fi and mobile data: swipe down twice, tap Edit (pencil), find Karen, then drag it into your active tiles. Tap it once to start listening; tap again to stop.")
        addLabel(helpCard, "KEEP KAREN AVAILABLE", 0xFF9B8CFF.toInt())
        addBody(helpCard, "Keep the ongoing Karen Wake notification visible. Set the app’s battery use to Unrestricted if your phone keeps stopping it.")
        val battery = button("OPEN APP BATTERY SETTINGS", 0xFF353044.toInt(), 0xFFF1F0F8.toInt()) {
            try {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            } catch (_: Exception) {
                Toast.makeText(this, "Open Karen Wake in Android App settings.", Toast.LENGTH_LONG).show()
            }
        }
        val batteryParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48))
        batteryParams.topMargin = dp(14)
        helpCard.addView(battery, batteryParams)
        val helpParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        helpParams.topMargin = dp(14)
        page.addView(helpCard, helpParams)

        val foot = TextView(this).apply {
            text = "Note: Android can stop microphone access after force-stop, reboot, or certain system restrictions. Open Karen Wake and tap Start again in those cases. The tile controls listening; it does not guarantee that Android will allow Assistant to open automatically in the background."
            textSize = 12f
            setTextColor(0xFF858B9D.toInt())
            setPadding(dp(4), dp(18), dp(4), 0)
        }
        page.addView(foot)
        setContentView(scroll)
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(0xFF1B2030.toInt())
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(0xFF1B2030.toInt())
            cornerRadius = dp(18).toFloat()
        }
    }

    private fun addLabel(parent: LinearLayout, text: String, color: Int) {
        parent.addView(TextView(this).apply {
            this.text = text
            textSize = 12f
            letterSpacing = 0.12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(color)
        })
    }

    private fun addBody(parent: LinearLayout, text: String) {
        parent.addView(TextView(this).apply {
            this.text = text
            textSize = 14f
            setTextColor(0xFFC3C7D4.toInt())
            setPadding(0, dp(9), 0, 0)
        })
    }

    private fun button(label: String, backgroundColor: Int, textColor: Int, action: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(textColor)
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(backgroundColor)
                cornerRadius = dp(14).toFloat()
            }
            isAllCaps = false
            setOnClickListener { action() }
        }
    }

    private fun requestPermissionsAndStart() {
        val needed = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) needed.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = needed.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), requestCode) else startListener()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == this.requestCode) {
            val audioGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (audioGranted) startListener()
            else Toast.makeText(this, "Microphone permission is required.", Toast.LENGTH_LONG).show()
        }
    }

    private fun startListener() {
        try {
            val intent = Intent(this, WakeListenerService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
            statusTitle.text = "●  STARTING"
            statusDetail.text = "Preparing the Indian English model…"
        } catch (e: Exception) {
            Toast.makeText(this, "Could not start: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun refreshStatus() {
        if (!::statusTitle.isInitialized) return
        val prefs = getSharedPreferences(WakeListenerService.PREFS, MODE_PRIVATE)
        val state = prefs.getString("state", "stopped") ?: "stopped"
        val message = prefs.getString("message", "Start listening to activate Karen.") ?: ""
        val (label, color) = when (state) {
            "listening" -> "●  LISTENING" to 0xFF77E0B0.toInt()
            "starting", "downloading", "recovering" -> "●  " + state.uppercase() to 0xFFFFC46B.toInt()
            "activated" -> "●  ACTIVATED" to 0xFF9B8CFF.toInt()
            "error" -> "●  NEEDS ATTENTION" to 0xFFFF8585.toInt()
            else -> "●  NOT LISTENING" to 0xFFFFC46B.toInt()
        }
        statusTitle.text = label
        statusTitle.setTextColor(color)
        statusDetail.text = message
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
