package com.balni.translator.phone

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Gemini API 키 암호화 저장소 — `EncryptedSharedPreferences`(Android Keystore AES256_GCM, 키 이름 AES256_SIV).
 *
 * · 키 원문은 이 휴대폰 Keystore 로 암호화되어 `balni_translator_secure_prefs` 에만 저장된다.
 *   소스·APK·GitHub 저장소·로그·크래시 기록 어디에도 들어가지 않는다.
 * · Keystore 를 쓸 수 없는 환경(에뮬레이터 등)에서는 같은 이름의 비공개 SharedPreferences 로 대체해 앱이 죽지 않게 한다.
 * · 마스킹은 표시 정책([SettingsPolicy.maskKey])일 뿐, 저장 자체가 평문이 아니다.
 */
object SecurePrefsSpec {
    const val SECURE_PREFS_NAME = "balni_translator_secure_prefs"
    const val MASTER_KEY_ALIAS = "balni_translator_master_key"
    const val KEY_GEMINI_API_KEY = "gemini_api_key"
    /** v1.6-FEEDBACK-EXIT-UPLOAD-01: 비공개 GitHub 음성제보 업로드 토큰(사용자가 설정에 1회 입력) */
    const val KEY_FEEDBACK_TOKEN = "feedback_github_token"
    val KEY_ENCRYPTION_SCHEME = EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV
    val VALUE_ENCRYPTION_SCHEME = EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    val MASTER_KEY_SCHEME = MasterKey.KeyScheme.AES256_GCM
}

class SecureKeyStore private constructor(private val prefs: SharedPreferences, val encrypted: Boolean) {

    fun getApiKey(): String = try {
        prefs.getString(SecurePrefsSpec.KEY_GEMINI_API_KEY, "") ?: ""
    } catch (_: Exception) {
        ""
    }

    fun setApiKey(value: String) {
        try {
            prefs.edit().putString(SecurePrefsSpec.KEY_GEMINI_API_KEY, value.trim()).apply()
        } catch (e: Exception) {
            Log.w(TAG, "API 키 저장 실패: ${e.javaClass.simpleName}")
        }
    }

    fun clearApiKey() {
        try {
            prefs.edit().remove(SecurePrefsSpec.KEY_GEMINI_API_KEY).apply()
        } catch (_: Exception) {
        }
    }

    /** v1.6: 음성제보 자동 업로드용 GitHub 토큰 — API 키와 같은 Keystore 저장소에 암호화 보관한다 */
    fun getFeedbackToken(): String = try {
        prefs.getString(SecurePrefsSpec.KEY_FEEDBACK_TOKEN, "") ?: ""
    } catch (_: Exception) {
        ""
    }

    fun setFeedbackToken(value: String) {
        try {
            prefs.edit().putString(SecurePrefsSpec.KEY_FEEDBACK_TOKEN, value.trim()).apply()
        } catch (e: Exception) {
            Log.w(TAG, "음성제보 토큰 저장 실패: ${e.javaClass.simpleName}")
        }
    }

    fun clearFeedbackToken() {
        try {
            prefs.edit().remove(SecurePrefsSpec.KEY_FEEDBACK_TOKEN).apply()
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val TAG = "SecureKeyStore"

        @Volatile private var instance: SecureKeyStore? = null

        fun get(context: Context): SecureKeyStore {
            instance?.let { return it }
            synchronized(this) {
                instance?.let { return it }
                val app = context.applicationContext ?: context
                val store = try {
                    val masterKey = MasterKey.Builder(app, SecurePrefsSpec.MASTER_KEY_ALIAS)
                        .setKeyScheme(SecurePrefsSpec.MASTER_KEY_SCHEME)
                        .build()
                    val prefs = EncryptedSharedPreferences.create(
                        app,
                        SecurePrefsSpec.SECURE_PREFS_NAME,
                        masterKey,
                        SecurePrefsSpec.KEY_ENCRYPTION_SCHEME,
                        SecurePrefsSpec.VALUE_ENCRYPTION_SCHEME
                    )
                    SecureKeyStore(prefs, encrypted = true)
                } catch (e: Exception) {
                    Log.w(TAG, "EncryptedSharedPreferences unavailable (${e.javaClass.simpleName}) — private fallback")
                    SecureKeyStore(app.getSharedPreferences(SecurePrefsSpec.SECURE_PREFS_NAME, Context.MODE_PRIVATE), encrypted = false)
                }
                instance = store
                return store
            }
        }

        fun resetForTests() {
            instance = null
        }
    }
}
