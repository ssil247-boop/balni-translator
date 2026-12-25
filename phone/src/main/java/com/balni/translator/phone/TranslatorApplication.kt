package com.balni.translator.phone

import android.app.Application

class TranslatorApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // 자체 크래시 기록기(CrashRecorder)를 가장 먼저 설치한다
        CrashRecorder.install(this)
        try {
            TranslatorRuntime.init(this)
        } catch (e: Throwable) {
            CrashRecorder.append(this, Thread.currentThread().name, e)
        }
        // v1.6-FEEDBACK-EXIT-UPLOAD-01: 지난번에 못 올린 음성제보가 남아 있으면 시작 시 다시 예약
        try {
            TranslatorFeedbackScheduler.enqueueIfPending(this)
        } catch (_: Exception) {
        }
    }

    override fun onTerminate() {
        try { MlKitTranslator.closeAll() } catch (_: Exception) {}
        super.onTerminate()
    }
}
