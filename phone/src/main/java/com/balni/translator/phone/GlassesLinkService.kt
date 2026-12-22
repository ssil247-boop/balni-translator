package com.balni.translator.phone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * 「안경 연결」을 켜 두면 도는 전경 서비스 — 블루투스 SPP 서버가 백그라운드에서도 살아 있게 한다.
 * 연결이 없으면 `안경 연결 대기 중`, 안경이 붙으면 `안경 연결됨 (N대)` 로 알림을 바꾼다.
 * Android 15+ `onTimeout()` 에서 예외 없이 안전 종료한다(Balni 공통 안전장치).
 */
class GlassesLinkService : Service() {

    companion object {
        private const val TAG = "TranslatorLinkService"
        private const val CHANNEL_ID = "translator_link"
        private const val NOTIFICATION_ID = 301

        @Volatile
        var instance: GlassesLinkService? = null
            private set

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, GlassesLinkService::class.java))
            } catch (e: Exception) {
                Log.w(TAG, "전경 서비스 시작 실패: ${e.message}")
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, GlassesLinkService::class.java))
            } catch (_: Exception) {
            }
        }

        fun refresh() {
            val svc = instance ?: return
            svc.handler.post { svc.updateNotification() }
        }
    }

    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        TranslatorRuntime.init(this)
        instance = this
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            TranslatorRuntime.init(this)
            if (!TranslatorRuntime.prefs.glassesLinkOn) {
                stopSelf()
                return START_NOT_STICKY
            }
            try {
                startForeground(NOTIFICATION_ID, buildNotification())
            } catch (e: Exception) {
                Log.w(TAG, "포그라운드 전환 실패 — 서비스 종료: ${e.message}")
                stopSelf()
                return START_NOT_STICKY
            }
            TranslatorRuntime.onLinkServiceStarted(this)
            // v1.2 P0-05: 권한 허용 뒤 재시작 요청 때 SPP 서버가 안 떠 있으면 다시 연다
            TranslatorRuntime.ensureLinkRunning()
            return START_STICKY
        } catch (e: Exception) {
            Log.w(TAG, "서비스 시작 처리 오류: ${e.message}")
            stopSelf()
            return START_NOT_STICKY
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "안경 연결 상태", NotificationManager.IMPORTANCE_LOW
            ).apply { description = "로키드 안경과의 블루투스 연결 상태" }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val count = TranslatorRuntime.linkClientCount()
        val text = if (count > 0) {
            "안경 연결됨 (${count}대) · ${GlassesLink.GLASSES_BT_NAME}"
        } else {
            "안경 연결 대기 중 — 로키드 안경 앱을 켜면 연결됩니다"
        }
        val pending = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Balni 양방향 통역 · 안경 연결")
            .setContentText(text)
            .setContentIntent(pending)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun updateNotification() {
        if (!TranslatorRuntime.prefs.glassesLinkOn) return
        try {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, buildNotification())
        } catch (e: Exception) {
            Log.w(TAG, "알림 갱신 실패: ${e.message}")
        }
    }

    override fun onDestroy() {
        instance = null
        TranslatorRuntime.onLinkServiceStopped()
        super.onDestroy()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "포그라운드 서비스 onTimeout(startId=$startId, type=$fgsType) — 안전 종료")
        try {
            TranslatorRuntime.onLinkServiceStopped()
            stopForegroundCompat()
            stopSelf()
        } catch (e: Exception) {
            Log.w(TAG, "onTimeout 정리 실패: ${e.message}")
            try { stopSelf() } catch (_: Exception) {}
        }
    }

    private fun stopForegroundCompat() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE)
            else @Suppress("DEPRECATION") stopForeground(true)
        } catch (_: Exception) {
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
