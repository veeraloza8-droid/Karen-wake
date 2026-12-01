package com.karenwake.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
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

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("Preparing offline voice model"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!running) {
            running = true
            worker = thread(name = "KarenWakeAudio") { prepareModelAndListen() }
        }
        return START_NOT_STICKY
    }

    private fun prepareModelAndListen() {
        try {
            val modelDir = File(filesDir, MODEL_DIR)
            if (!File(modelDir, "conf").exists()) {
                updateNotification("Downloading offline English model (first run)")
                downloadAndExtractModel(modelDir)
            }
            model = Model(modelDir.absolutePath)
            updateNotification("Listening locally for “Hey Karen”")
            listenLoop()
        } catch (e: Exception) {
            if (running) {
                Log.e(TAG, "Wake listener failed", e)
                updateNotification("Setup failed — open app and try again")
                stopSelf()
            }
        }
    }

    private fun downloadAndExtractModel(destination: File) {
        val zipFile = File(cacheDir, "vosk-model.zip")
        URL(MODEL_URL).openStream().use { input ->
            BufferedInputStream(input).use { buffered ->
                FileOutputStream(zipFile).use { output -> buffered.copyTo(output) }
            }
        }
        val temp = File(filesDir, "vosk-unpack").apply { deleteRecursively(); mkdirs() }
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
        if (!File(temp, "conf").exists()) throw IllegalStateException("Model archive layout was not recognized")
        destination.deleteRecursively()
        if (!temp.renameTo(destination)) throw IllegalStateException("Could not install offline model")
        zipFile.delete()
    }

    /**
     * AudioRecord is deliberately recreated for every listening session.
     * Android Assistant may take the microphone after a wake phrase; the old
     * AudioRecord can then become invalid even after Assistant closes.
     */
    private fun listenLoop() {
        val sampleRate = 16000
        var lastWakeAt = 0L

        while (running) {
            var audio: AudioRecord? = null
            var recognizer: Recognizer? = null
            var wakeDetected = false

            try {
                val minBuffer = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                if (minBuffer <= 0) throw IllegalStateException("Microphone is unavailable")

                audio = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuffer, 8192)
                )
                recorder = audio

                if (audio.state != AudioRecord.STATE_INITIALIZED) {
                    throw IllegalStateException("Could not initialize microphone")
                }

                val activeModel = model ?: throw IllegalStateException("Voice model is not loaded")
                recognizer = Recognizer(activeModel, sampleRate.toFloat())
                val buffer = ShortArray(2048)
                audio.startRecording()
                updateNotification("Listening locally for “Hey Karen”")

                while (running) {
                    val count = audio.read(buffer, 0, buffer.size)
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
                if (running) Log.w(TAG, "Microphone session failed; will recreate it", e)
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
                try {
                    recognizer?.close()
                } catch (e: Exception) {
                    Log.w(TAG, "Error closing recognizer", e)
                }
            }

            // Give Android Assistant time to release the microphone. If audio
            // initialization failed, retry instead of permanently killing the loop.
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

        // Common recognizer spellings for the same spoken name, including
        // "Karan", which is a frequent Indian-English phonetic rendering.
        return Regex("\\bhey\\s+(karen|caren|karin|keren|karren|karan|kairen)\\b")
            .containsMatchIn(normalized)
    }

    private fun launchAssistant() {
        updateNotification("Wake phrase detected")
        try {
            val voice = Intent(Intent.ACTION_VOICE_COMMAND)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                startActivity(voice)
            } catch (_: Exception) {
                startActivity(Intent(Intent.ACTION_ASSIST).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        } catch (e: Exception) {
            Log.w(TAG, "Android blocked assistant launch from background", e)
        }
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, buildNotification(message))
    }

    private fun buildNotification(message: String): Notification {
        val pending = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("Karen Wake")
                .setContentText(message)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(pending)
                .setOngoing(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("Karen Wake")
                .setContentText(message)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(pending)
                .setOngoing(true)
                .build()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Karen Wake",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        running = false
        try { recorder?.stop() } catch (_: Exception) {}
        worker?.interrupt()
        model?.close()
        model = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "KarenWake"
        private const val CHANNEL_ID = "karen_wake"
        private const val NOTIFICATION_ID = 7001
        private const val MODEL_DIR = "vosk-model"
        private const val MODEL_URL =
            "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
        private const val WAKE_COOLDOWN_MS = 5000L
        private const val ASSISTANT_HANDOFF_DELAY_MS = 2500L
        private const val RETRY_DELAY_MS = 1200L
    }
}
