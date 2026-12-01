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
            Log.e(TAG, "Wake listener failed", e)
            updateNotification("Setup failed — open app and try again")
            stopSelf()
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

    private fun listenLoop() {
        val sampleRate = 16000
        val minBuffer = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) throw IllegalStateException("Microphone is unavailable")
        val audio = AudioRecord(MediaRecorder.AudioSource.MIC, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer, 4096))
        recorder = audio
        if (audio.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("Could not initialize microphone")
        val recognizer = Recognizer(model, sampleRate.toFloat())
        val buffer = ShortArray(2048)
        audio.startRecording()
        try {
            while (running) {
                val count = audio.read(buffer, 0, buffer.size)
                if (count > 0) {
                    val bytes = ByteArray(count * 2)
                    for (i in 0 until count) {
                        bytes[i * 2] = (buffer[i].toInt() and 0xff).toByte()
                        bytes[i * 2 + 1] = (buffer[i].toInt() shr 8).toByte()
                    }
                    if (recognizer.acceptWaveForm(bytes, bytes.size)) {
                        val result = JSONObject(recognizer.result).optString("text")
                        if (isWakePhrase(result)) launchAssistant()
                    } else {
                        val partial = JSONObject(recognizer.partialResult).optString("partial")
                        if (isWakePhrase(partial)) launchAssistant()
                    }
                }
            }
        } finally {
            try { audio.stop() } catch (_: Exception) {}
            audio.release()
            recorder = null
            recognizer.close()
        }
    }

    private fun isWakePhrase(text: String): Boolean {
        val normalized = text.lowercase().replace(Regex("[^a-z ]"), " ").replace(Regex("\\s+"), " ").trim()
        return normalized.contains("hey karen") || normalized.contains("hey caren")
    }

    private fun launchAssistant() {
        updateNotification("Wake phrase detected")
        try {
            val voice = Intent(Intent.ACTION_VOICE_COMMAND).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { startActivity(voice) } catch (_: Exception) {
                startActivity(Intent(Intent.ACTION_ASSIST).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        } catch (e: Exception) {
            Log.w(TAG, "Android blocked assistant launch from background", e)
        }
        updateNotification("Listening locally for “Hey Karen”")
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(message))
    }

    private fun buildNotification(message: String): Notification {
        val pending = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Karen Wake")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(pending)
            .setOngoing(true)
            .build()
        else {
            @Suppress("DEPRECATION")
            Notification.Builder(this).setContentTitle("Karen Wake").setContentText(message)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentIntent(pending).setOngoing(true).build()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Karen Wake", NotificationManager.IMPORTANCE_LOW)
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
        private const val MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
    }
}
