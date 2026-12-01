package com.karenwake.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val requestCode = 41
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 36, 28, 36)
            setBackgroundColor(0xFFF7F5FC.toInt())
        }
        val title = TextView(this).apply {
            text = "KAREN WAKE"
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF282333.toInt())
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "Your voice. Your shortcut."
            textSize = 16f
            setTextColor(0xFF665F75.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 26)
        }
        status = TextView(this).apply {
            text = "Ready when you are"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(0xFF514866.toInt())
            setPadding(0, 12, 0, 22)
        }
        val start = Button(this).apply {
            text = "START LISTENING"
            setOnClickListener { requestPermissionsAndStart() }
        }
        val stop = Button(this).apply {
            text = "STOP LISTENING"
            setOnClickListener {
                stopService(Intent(this@MainActivity, WakeListenerService::class.java))
                status.text = "Karen Wake is stopped"
            }
        }
        val note = TextView(this).apply {
            text = "Wake phrase: “Hey Karen”\\nDetection runs on-device with an offline speech model. Downloading that model requires internet the first time."
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(0xFF777080.toInt())
            setPadding(8, 24, 8, 0)
        }
        root.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(subtitle)
        root.addView(status)
        root.addView(start, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(stop, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(note)
        setContentView(root)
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
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) startListener()
            else Toast.makeText(this, "Microphone permission is required.", Toast.LENGTH_LONG).show()
        }
    }

    private fun startListener() {
        try {
            val intent = Intent(this, WakeListenerService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
            status.text = "Starting offline wake-word detection…"
        } catch (e: Exception) {
            Toast.makeText(this, "Could not start: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}
