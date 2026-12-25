package com.balni.translator.shared.update

import java.util.Locale

import com.balni.translator.shared.MiniJson
import com.balni.translator.shared.asList
import com.balni.translator.shared.asMap
import com.balni.translator.shared.num
import com.balni.translator.shared.str

data class ReleaseAsset(
    val name: String,
    val size: Long = 0L,
    val updatedAt: String = "",
    val downloadUrl: String = ""
)

data class ReleaseInfo(
    val tagName: String = "",
    val versionCode: Int = 0,
    val versionName: String = "",
    val title: String = "",
    val notes: String = "",
    val publishedAt: String = "",
    val assets: List<ReleaseAsset> = emptyList()
) {
    fun asset(name: String): ReleaseAsset? = assets.firstOrNull { it.name == name }

    /**
     * 폰·안경 APK 자산 이름은 버전마다 바뀐다 — `BalniTranslator-Phone-v1.0.apk`,
     * `BalniTranslator-Glasses-v1.0.apk`. 정확한 이름 대신 접두사로 찾고,
     * 릴리스 본문의 `VERSION_NAME` 과 이름이 맞는 자산을 먼저 고른다.
     */
    val phoneApk: ReleaseAsset?
        get() = versionedAsset(PHONE_ASSET_PREFIX) ?: asset("balni-translator-phone.apk")

    val glassesApk: ReleaseAsset?
        get() = versionedAsset(GLASSES_ASSET_PREFIX) ?: asset("balni-translator-glasses.apk")

    private fun versionedAsset(prefix: String): ReleaseAsset? {
        val candidates = assets.filter { it.name.startsWith(prefix) && it.name.endsWith(APK_SUFFIX) }
        if (candidates.isEmpty()) return null
        if (versionName.isNotBlank()) {
            val expected = "$prefix" + "v${versionName}$APK_SUFFIX"
            candidates.firstOrNull { it.name == expected }?.let { return it }
        }
        return candidates.first()
    }

    val sha256Asset: ReleaseAsset? get() = asset(SHA_ASSET)

    fun displayVersion(): String = when {
        versionName.isNotBlank() -> "v$versionName"
        versionCode > 0 -> "v$versionCode"
        tagName.isNotBlank() -> tagName
        else -> "?"
    }

    companion object {
        const val REPO_OWNER = "ssil247-boop"
        const val REPO_NAME = "balni-translator"
        const val RELEASE_TAG = "apk-latest"
        const val PHONE_ASSET_PREFIX = "BalniTranslator-Phone-"
        const val GLASSES_ASSET_PREFIX = "BalniTranslator-Glasses-"
        const val APK_SUFFIX = ".apk"
        const val SHA_ASSET = "sha256.txt"

        /** v1.0 릴리스 자산 이름 (문서·검증용) */
        const val PHONE_ASSET_V1_0 = "BalniTranslator-Phone-v1.0.apk"
        const val GLASSES_ASSET_V1_0 = "BalniTranslator-Glasses-v1.0.apk"

        /** v1.1 릴리스 자산 이름 (2026-12-19 — 마이크 듣기 · API 키 보기/복사) */
        const val PHONE_ASSET_V1_1 = "BalniTranslator-Phone-v1.1.apk"
        const val GLASSES_ASSET_V1_1 = "BalniTranslator-Glasses-v1.1.apk"
    }
}

/** GitHub API 응답(JSON)·`sha256.txt`·릴리스 노트를 순수 Kotlin 으로 파싱한다. */
object ReleaseManifest {

    private val VERSION_CODE_LINE = Regex("""VERSION_CODE\s*=\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val VERSION_NAME_LINE = Regex("""VERSION_NAME\s*=\s*([0-9]+(?:\.[0-9]+)*)""", RegexOption.IGNORE_CASE)

    fun parseReleaseJson(json: String): ReleaseInfo? {
        val map = runCatching { MiniJson.parseObject(json) }.getOrNull() ?: return null
        if (!map.containsKey("assets") && !map.containsKey("tag_name")) return null
        val body = map.str("body")
        val assets = map["assets"].asList().mapNotNull { node ->
            val m = node.asMap() ?: return@mapNotNull null
            val name = m.str("name")
            if (name.isBlank()) null else ReleaseAsset(
                name = name,
                size = m.num("size").toLong(),
                updatedAt = m.str("updated_at"),
                downloadUrl = m.str("browser_download_url")
            )
        }
        return ReleaseInfo(
            tagName = map.str("tag_name"),
            versionCode = versionCodeOf(body),
            versionName = versionNameOf(body),
            title = map.str("name"),
            notes = body,
            publishedAt = map.str("published_at"),
            assets = assets
        )
    }

    fun versionCodeOf(notes: String): Int =
        VERSION_CODE_LINE.find(notes)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

    fun versionNameOf(notes: String): String =
        VERSION_NAME_LINE.find(notes)?.groupValues?.getOrNull(1)?.trim().orEmpty()

    /** `sha256sum` 형식(`<64자리 hex>  <파일명>`) — 주석·빈 줄·잘못된 줄은 버린다. */
    fun parseSha256(text: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val parts = line.split(Regex("\\s+"), limit = 2)
            if (parts.size < 2) continue
            val hash = parts[0].lowercase(Locale.ROOT)
            if (hash.length != 64 || !hash.all { it in "0123456789abcdef" }) continue
            val name = parts[1].trim().removePrefix("*").substringAfterLast('/')
            if (name.isBlank()) continue
            out[name] = hash
        }
        return out
    }

    fun sha256For(text: String, assetName: String): String? = parseSha256(text)[assetName]

    fun sha256Matches(expected: String?, actual: String?): Boolean {
        val e = expected?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val a = actual?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return e.length == 64 && e == a
    }
}
