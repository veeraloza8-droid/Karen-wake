package com.karenwake.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URL
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

class WakeListenerService : Service() {
    @Volatile private var running = false
    @Volatile private var recorder: AudioRecord? = null
    private var worker: Thread? = null
    private var model: Model? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startAsForeground(buildNotification("Starting Karen Wake…"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopListener()
            stopSelf()
            return START_NOT_STICKY
        }
        if (!running) {
            running = true
            saveState("starting", "Preparing Indian English voice model")
            acquireCpuWakeLock()
            worker = thread(name = "KarenWakeAudio") { prepareModelAndListen() }
        }
        // Ask Android to recreate the service after a process reclaim. Android
        // may still deny microphone access on a background recreation.
        return START_STICKY
    }

    private fun startAsForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun acquireCpuWakeLock() {
        try {
            val pm = getSystemService(PowerManager::class.java)
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "KarenWake::Listener").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not acquire CPU wake lock", e)
        }
    }

    private fun prepareModelAndListen() {
        try {
            val modelDir = File(filesDir, MODEL_DIR)
            if (!File(modelDir, "conf").exists()) {
                updateStatus("downloading", "Downloading Indian English model (36 MB)")
                downloadAndExtractModel(modelDir)
            }
            model = Model(modelDir.absolutePath)
            updateStatus("listening", "Listening for “Hey Karen” · Indian English")
            listenLoop()
        } catch (e: Exception) {
            if (running) {
                Log.e(TAG, "Wake listener failed", e)
                updateStatus("error", "Setup failed. Open the app to retry.")
                stopSelf()
            }
        }
    }

    private fun downloadAndExtractModel(destination: File) {
        val zipFile = File(cacheDir, "vosk-indian-english.zip")
        URL(MODEL_URL).openStream().use { input ->
            BufferedInputStream(input).use { buffered ->
                FileOutputStream(zipFile).use { output -> buffered.copyTo(output) }
            }
        }
        val temp = File(filesDir, "vosk-indian-unpack").apply { deleteRecursively(); mkdirs() }
        ZipInputStream(BufferedInputStream(zipFile.inputStream())).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.substringAfter('/', "")
                if (name.isNotEmpty()) {
                    val out = File(temp, name)
                    if (entry.isDirectory) out.mkdirs() else {
                        out.parentFile?.mkdirs()
                        FileOutputStream(out).use { zip.copyTo(it) }
                    }
                }
                zip.closeEntry()
            }
        }
        if (!File(temp, "conf").exists()) {
            temp.deleteRecursively()
            zipFile.delete()
            throw IllegalStateException("Indian English model archive layout was not recognized")
        }
        destination.deleteRecursively()
        if (!temp.renameTo(destination)) throw IllegalStateException("Could not install Indian English model")
        zipFile.delete()
    }

    private fun listenLoop() {
        val sampleRate = 16000
        var lastWakeAt = 0L

        while (running) {
            var audio: AudioRecord? = null
            var recognizer: Recognizer? = null
            var wakeDetected = false

            try {
                updateStatus("recovering", "Opening microphone…")
                val minBuffer = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                if (minBuffer <= 0) throw IllegalStateException("Microphone is unavailable")

                audio = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuffer * 2, 16384)
                )
                recorder = audio

                if (audio.state != AudioRecord.STATE_INITIALIZED) {
                    throw IllegalStateException("Could not initialize microphone")
                }

                val activeModel = model ?: throw IllegalStateException("Voice model is not loaded")
                recognizer = Recognizer(activeModel, sampleRate.toFloat(), WAKE_GRAMMAR)
                val buffer = ShortArray(2048)
                audio.startRecording()
                updateStatus("listening", "Listening for “Hey Karen” · Indian English")

                while (running) {
                    val count = audio.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                    if (count > 0) {
                        val bytes = ByteArray(count * 2)
                        for (i in 0 until count) {
                            bytes[i * 2] = (buffer[i].toInt() and 0xff).toByte()
                            bytes[i * 2 + 1] = (buffer[i].toInt() shr 8).toByte()
                        }

                        val complete = recognizer.acceptWaveForm(bytes, bytes.size)
                        val spoken = if (complete) {
                            JSONObject(recognizer.result).optString("text")
                        } else {
                            JSONObject(recognizer.partialResult).optString("partial")
                        }

                        val now = SystemClock.elapsedRealtime()
                        if (now - lastWakeAt > WAKE_COOLDOWN_MS && isWakePhrase(spoken)) {
                            lastWakeAt = now
                            wakeDetected = true
                            updateStatus("activated", "Hey Karen detected · Opening Assistant")
                            launchAssistant()
                            break
                        }
                    } else if (count < 0) {
                        throw IllegalStateException("Microphone read failed: $count")
                    }
                }
            } catch (e: InterruptedException) {
                if (running) Log.w(TAG, "Listener wait interrupted", e)
            } catch (e: Exception) {
                if (running) {
                    Log.w(TAG, "Microphone session failed; will recreate it", e)
                    updateStatus("recovering", "Microphone interrupted · Trying again")
                }
            } finally {
                try {
                    audio?.let {
                        if (it.recordingState == AudioRecord.RECORDSTATE_RECORDING) it.stop()
                        it.release()
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Error releasing microphone", e)
                }
                recorder = null
                try { recognizer?.close() } catch (e: Exception) {
                    Log.w(TAG, "Error closing recognizer", e)
                }
            }

            if (running) {
                try {
                    Thread.sleep(if (wakeDetected) ASSISTANT_HANDOFF_DELAY_MS else RETRY_DELAY_MS)
                } catch (_: InterruptedException) {
                    if (!running) break
                }
            }
        }
    }

    private fun isWakePhrase(text: String): Boolean {
        val normalized = text.lowercase()
            .replace(Regex("[^a-z ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return Regex("\\bhey\\s+(karen|caren|karin|keren|karren|karan|kairen|carin|kaaren)\\b")
            .containsMatchIn(normalized)
    }

    private fun launchAssistant() {
        try {
            val voice = Intent(Intent.ACTION_VOICE_COMMAND).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                startActivity(voice)
            } catch (_: Exception) {
                startActivity(Intent(Intent.ACTION_ASSIST).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        } catch (e: Exception) {
            Log.w(TAG, "Android blocked assistant launch from background", e)
            updateStatus("listening", "Wake phrase heard · Android blocked Assistant launch")
        }
    }

    private fun stopListener() {
        running = false
        try { recorder?.stop() } catch (_: Exception) {}
        worker?.interrupt()
        try { wakeLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
        wakeLock = null
        val currentState = getSharedPreferences(PREFS, MODE_PRIVATE).getString("state", "stopped")
        if (currentState != "error") saveState("stopped", "Karen Wake is stopped")
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
    }

    private fun saveState(state: String, message: String) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putString("state", state)
            .putString("message", message)
            .apply()
    }

    private fun updateStatus(state: String, message: String) {
        saveState(state, message)
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(message))
    }

    private fun buildNotification(message: String): Notification {
        val pending = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, WakeListenerService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("Karen Wake")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(pending)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopIntent)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Karen Wake", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        stopListener()
        try { model?.close() } catch (_: Exception) {}
        model = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val PREFS = "karen_wake_state"
        const val ACTION_STOP = "com.karenwake.app.STOP"
        private const val TAG = "KarenWake"
        private const val CHANNEL_ID = "karen_wake"
        private const val NOTIFICATION_ID = 7001
        private const val MODEL_DIR = "vosk-model-small-en-in-0.4"
        private const val MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-en-in-0.4.zip"
        private const val WAKE_GRAMMAR = """["hey karen", "hey caren", "hey karin", "hey keren", "hey karren", "hey karan", "hey kairen", "hey carin", "hey kaaren", "[unk]"]"""
        private const val WAKE_COOLDOWN_MS = 5000L
        private const val ASSISTANT_HANDOFF_DELAY_MS = 3000L
        private const val RETRY_DELAY_MS = 1500L
    }
}
