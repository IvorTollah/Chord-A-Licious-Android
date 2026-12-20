package nz.co.chordalicious.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/**
 * Listens to the sound other apps are playing on this phone (Android 10 and later). The person approves it once with Android's own
 * "start recording" prompt. Apps can switch capture off for themselves; then only silence arrives. Sound goes to [onChunk] as
 * 16-bit mono at 22050 Hz, the form the server's live analysis takes, together with its loudest sample.
 */
class CaptureService : Service() {
    companion object {
        @Volatile var running = false
        @Volatile var onChunk: ((ByteArray, Int) -> Unit)? = null
        @Volatile var onStopped: (() -> Unit)? = null
        private const val CH = "capture"
        fun supported() = Build.VERSION.SDK_INT >= 29
        fun start(c: Context, resultCode: Int, data: Intent) {
            val i = Intent(c, CaptureService::class.java).putExtra("code", resultCode).putExtra("data", data)
            c.startForegroundService(i)
        }
        fun stop(c: Context) { c.stopService(Intent(c, CaptureService::class.java)) }
        /** Shows how the listening is going in the notification, so it can be followed from any other app; tapping it returns to Chord-A-Licious. */
        fun status(c: Context, text: String) {
            if (!running) return
            try { (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(77, note(c, text)) } catch (_: Exception) {}
        }
        /** The song has been worked out while the person was in another app: say so, and open it when tapped. */
        fun done(c: Context, title: String) {
            try {
                val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.createNotificationChannel(NotificationChannel("done", "Song ready", NotificationManager.IMPORTANCE_DEFAULT))
                val open = PendingIntent.getActivity(c, 1, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT), PendingIntent.FLAG_IMMUTABLE)
                nm.notify(78, Notification.Builder(c, "done").setSmallIcon(R.drawable.ic_stat_listen).setContentTitle("Your song is ready").setContentText(title + ": tap to open the chords").setContentIntent(open).setAutoCancel(true).build())
            } catch (_: Exception) {}
        }
        private fun note(c: Context, text: String): Notification {
            val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT), PendingIntent.FLAG_IMMUTABLE)
            return Notification.Builder(c, CH).setSmallIcon(R.drawable.ic_stat_listen).setContentTitle("Chord-A-Licious is listening to this phone")
                .setContentText(text).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).build()
        }
    }

    private var proj: MediaProjection? = null
    private var rec: AudioRecord? = null
    @Volatile private var go = false

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i == null || Build.VERSION.SDK_INT < 29) { stopSelf(); return START_NOT_STICKY }
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH, "Listening to this phone", NotificationManager.IMPORTANCE_LOW))
        val n = note(this, "Tap to go back and watch the chords")
        try { startForeground(77, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) } catch (_: Exception) { stopSelf(); return START_NOT_STICKY }
        val code = i.getIntExtra("code", 0)
        @Suppress("DEPRECATION") val data = i.getParcelableExtra<Intent>("data")
        if (data == null) { stopSelf(); return START_NOT_STICKY }
        try {
            val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val p = mpm.getMediaProjection(code, data) ?: run { stopSelf(); return START_NOT_STICKY }
            p.registerCallback(object : MediaProjection.Callback() { override fun onStop() { stopSelf() } }, Handler(Looper.getMainLooper()))
            proj = p
            val cfg = AudioPlaybackCaptureConfiguration.Builder(p)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME).addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build()
            val fmt = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(44100).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build()
            val r = AudioRecord.Builder().setAudioFormat(fmt).setAudioPlaybackCaptureConfig(cfg).setBufferSizeInBytes(44100 * 4).build()
            rec = r
            if (r.state != AudioRecord.STATE_INITIALIZED) { stopSelf(); return START_NOT_STICKY }
            r.startRecording()
        } catch (_: Exception) { stopSelf(); return START_NOT_STICKY }
        go = true; running = true
        Thread {
          try {
            val r = rec ?: return@Thread
            val buf = ShortArray(4410 * 2)                           // 0.1 s of stereo at 44.1 kHz
            while (go) {
                val n = r.read(buf, 0, buf.size)
                if (n < 0) break
                if (n < 4) continue
                val frames = n / 4                                   // two stereo frames become one mono sample: 22.05 kHz
                val out = ByteArray(frames * 2); var peak = 0
                for (k in 0 until frames) {
                    val v = (buf[4 * k] + buf[4 * k + 1] + buf[4 * k + 2] + buf[4 * k + 3]) / 4
                    out[2 * k] = (v and 0xFF).toByte(); out[2 * k + 1] = ((v shr 8) and 0xFF).toByte()
                    val a = if (v < 0) -v else v; if (a > peak) peak = a
                }
                onChunk?.invoke(out, peak)
            }
          } catch (_: Throwable) { go = false }
        }.start()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        go = false; running = false
        try { rec?.stop() } catch (_: Exception) {}
        try { rec?.release() } catch (_: Exception) {}
        try { proj?.stop() } catch (_: Exception) {}
        rec = null; proj = null
        onStopped?.invoke()
        super.onDestroy()
    }
}
