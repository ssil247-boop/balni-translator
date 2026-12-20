package com.balni.translator.shared.update

/**
 * 「업데이트 확인 · 자동 펌업」 판단 규칙.
 *  · 자동 펌업(연결 시 안경 자동 펌업)은 **항상 기본 ON** (`Prefs.DEFAULT_AUTO_PUSH_GLASSES = true`).
 *  · 새 APK 내려받기는 비밀번호 게이트(폰 `UpdatePasswordGate`)를 거친다 — 자동 펌업 경로는
 *    이미 내려받아 둔 APK 만 안경으로 보낸다(`UpdateManager.PASSWORD_REQUIRED_MESSAGE`).
 *  · 안경 앱 버전은 안경이 접속할 때 `version_info` 로 알려 준다.
 */
object UpdatePolicy {

    const val UNKNOWN_VERSION_CODE = -1

    /** 자동 펌업 경로가 새 APK 를 내려받으려 할 때 보여 주는 문구(비밀번호 원문 없음) */
    const val PASSWORD_REQUIRED_MESSAGE =
        "새 APK 내려받기에는 펌업 비밀번호가 필요합니다 — ⚙ → 🔄 펌업에서 직접 시작하세요"

    /** 안경이 자기 버전을 알려 준 적이 있는가(0 이하 = 미확인) */
    fun glassesVersionCodeOk(versionCode: Int?): Boolean = versionCode != null && versionCode > 0

    fun isNewer(remoteVersionCode: Int?, localVersionCode: Int): Boolean =
        remoteVersionCode != null && remoteVersionCode > 0 && remoteVersionCode > localVersionCode

    fun phoneStatusText(
        localVersionCode: Int,
        localVersionName: String,
        remote: ReleaseInfo?
    ): String = when {
        remote == null || remote.versionCode <= 0 -> "업데이트 정보를 확인하지 못했습니다"
        isNewer(remote.versionCode, localVersionCode) -> "새 버전 있음 (${remote.displayVersion()}) → 지금 업데이트"
        else -> "최신 버전 사용 중 (v$localVersionName)"
    }

    fun bannerText(localVersionCode: Int, remote: ReleaseInfo?): String =
        if (remote != null && isNewer(remote.versionCode, localVersionCode)) {
            "새 버전 ${remote.displayVersion()} 있음 · 지금 업데이트"
        } else {
            ""
        }

    fun glassesVersionText(versionCode: Int?, versionName: String = ""): String = when {
        versionCode == null || versionCode <= 0 -> "안경 버전 미확인"
        versionName.isNotBlank() -> "안경 v$versionName"
        else -> "안경 v$versionCode"
    }

    /**
     * 자동 펌업으로 안경에 보낼지 판단.
     * [alreadyDownloaded] 가 false 면(=새로 내려받아야 하면) 자동 펌업은 보내지 않는다 — 비밀번호 게이트는 수동 경로에만 있다.
     */
    fun shouldPushGlasses(
        glassesVersionCode: Int?,
        remoteVersionCode: Int?,
        autoPushEnabled: Boolean,
        glassesConnected: Boolean,
        alreadyPushedVersionCode: Int = 0,
        alreadyDownloaded: Boolean = true
    ): Boolean {
        if (!autoPushEnabled || !glassesConnected) return false
        if (!alreadyDownloaded) return false
        val remote = remoteVersionCode ?: return false
        if (remote <= 0) return false
        if (alreadyPushedVersionCode >= remote) return false
        val glasses = glassesVersionCode ?: UNKNOWN_VERSION_CODE
        return glasses < remote
    }

    fun transferProgressText(sentChunks: Int, totalChunks: Int): String =
        "안경 전송 중 ${ApkTransfer.progressPercent(sentChunks, totalChunks)}%..."

    fun transferDoneText(versionName: String = ""): String {
        val v = if (versionName.isBlank()) "" else " ($versionName)"
        return "안경 앱 전송 완료$v — 안경 화면에서 설치를 확인하세요"
    }

    fun transferFailedText(reason: String): String =
        "안경 전송 실패${if (reason.isBlank()) "" else ": $reason"}"

    fun downloadProgressText(sentBytes: Long, totalBytes: Long): String {
        val pct = if (totalBytes <= 0L) 0 else ((sentBytes * 100) / totalBytes).toInt().coerceIn(0, 100)
        return "새 버전 내려받는 중 $pct%..."
    }
}
