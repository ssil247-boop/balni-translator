package com.balni.translator.phone

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer

/**
 * v1.6-VOICE-FEEDBACK-TAB-01: 녹음한 PCM(16kHz mono 16-bit)을 **AAC-LC `.m4a`**(MPEG_4 컨테이너)로 인코딩한다.
 *
 * - `work/rokid-maps` 의 같은 이름 인코더 패턴(MediaCodec+MediaMuxer, 5초 상한, 실패 시 파일 삭제)을
 *   Balni 양방향 통역 앱 안에 독립 구현으로 옮겼다(그 저장소는 수정하지 않는다).
 * - 실패하면 false — 호출부는 오디오 없이 STT 글 + JSON 만 저장한다(정직한 한계).
 */
object M4aAudioEncoder {
    const val SAMPLE_RATE = 16_000
    const val BIT_RATE = 32_000
    const val TIMEOUT_US = 10_000L

    fun encodePcmToM4a(pcm: ByteArray, outFile: File, sampleRate: Int = SAMPLE_RATE): Boolean {
        if (pcm.size < 2) return false
        val aligned = pcm.size - (pcm.size % 2)
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        return try {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val info = MediaCodec.BufferInfo()
            var trackIndex = -1
            var muxerStarted = false
            var offset = 0
            var inputDone = false
            var outputDone = false
            // 코덱이 EOS 를 안 줄 때 무한 대기(ANR) 방지 — 최대 5초 상한
            val startedAtMs = System.currentTimeMillis()
            val maxLoopMs = 5_000L
            while (!outputDone) {
                if (System.currentTimeMillis() - startedAtMs > maxLoopMs) {
                    return false
                }
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx) ?: ByteBuffer.allocate(0)
                        buf.clear()
                        val chunk = minOf(buf.capacity(), aligned - offset)
                        if (chunk <= 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            buf.put(pcm, offset, chunk)
                            codec.queueInputBuffer(inIdx, 0, chunk, offset * 1000L / (sampleRate * 2), 0)
                            offset += chunk
                            if (offset >= aligned) {
                                val endIdx = codec.dequeueInputBuffer(TIMEOUT_US)
                                if (endIdx >= 0) {
                                    codec.queueInputBuffer(endIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                }
                            }
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (muxerStarted) return false
                        trackIndex = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                    outIdx >= 0 -> {
                        if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                            info.size = 0
                        }
                        if (info.size > 0 && muxerStarted) {
                            val outBuf = codec.getOutputBuffer(outIdx) ?: return false
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            muxer.writeSampleData(trackIndex, outBuf, info)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    }
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone -> {
                        // 잠시 더 기다린다(다음 루프에서 5초 상한 검사)
                    }
                }
            }
            true
        } catch (_: Exception) {
            try { outFile.delete() } catch (_: Exception) {}
            false
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            try { if (muxer != null) muxer.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
        }
    }
}
