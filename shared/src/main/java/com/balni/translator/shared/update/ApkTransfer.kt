package com.balni.translator.shared.update

import java.security.MessageDigest
import java.util.Base64

/**
 * APK 를 블루투스 SPP 로 나눠 보내기 위한 조각 계산·인코딩 도우미.
 *
 * Balni 내비 / Balni 부동산 급매에서 쓰던 방식(3,072바이트 조각 → Base64 → JSON `apk_chunk` 한 줄)을
 * 그대로 따르며, 받는 쪽이 SHA-256 으로 원본과 같은지 확인할 수 있게 했다.
 * 순수 Kotlin/JVM 이라 폰·안경·단위 테스트가 같은 코드를 쓴다.
 */
object ApkTransfer {

    /** 한 조각의 원본 바이트 수 — SPP 한 줄이 너무 길어지지 않게 3KB */
    const val CHUNK_BYTES = 3072

    fun totalChunks(size: Long): Int =
        if (size <= 0L) 0 else ((size + CHUNK_BYTES - 1) / CHUNK_BYTES).toInt()

    fun totalChunks(bytes: ByteArray): Int = totalChunks(bytes.size.toLong())

    fun chunkRange(size: Long, index: Int): IntRange {
        val from = index.coerceAtLeast(0) * CHUNK_BYTES
        val to = minOf(from + CHUNK_BYTES, size.toInt()).coerceAtLeast(from)
        return from until to
    }

    fun chunkAt(bytes: ByteArray, index: Int): ByteArray {
        val range = chunkRange(bytes.size.toLong(), index)
        return bytes.copyOfRange(range.first, range.last + 1)
    }

    fun encodeChunk(bytes: ByteArray, index: Int): String =
        Base64.getEncoder().encodeToString(chunkAt(bytes, index))

    fun decodeChunk(data: String): ByteArray? = try {
        Base64.getDecoder().decode(data)
    } catch (_: IllegalArgumentException) {
        null
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    fun sha256Hex(input: java.io.InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(32 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
        val bytes = digest.digest()
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    fun progressPercent(sentChunks: Int, totalChunks: Int): Int =
        if (totalChunks <= 0) 0 else (sentChunks.coerceIn(0, totalChunks) * 100 / totalChunks)

    fun assemble(chunks: List<ByteArray>, totalSize: Long): ByteArray {
        val out = ByteArray(totalSize.toInt().coerceAtLeast(0))
        var offset = 0
        for (chunk in chunks) {
            if (offset + chunk.size > out.size) break
            chunk.copyInto(out, offset)
            offset += chunk.size
        }
        return out
    }

    private val HEX = "0123456789abcdef".toCharArray()
}
