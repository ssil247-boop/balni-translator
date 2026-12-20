package com.balni.translator.shared

import com.balni.translator.shared.audio.PcmAudio
import com.balni.translator.shared.audio.VadDetector
import com.balni.translator.shared.turn.TurnEvent
import com.balni.translator.shared.turn.TurnState
import com.balni.translator.shared.turn.TurnStateMachine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioAndTurnExtraTest {

    private fun tone(ms: Int, amplitude: Int = 4000): ByteArray {
        val samples = 16 * ms // 16kHz = 16 samples/ms
        val out = ByteArray(samples * 2)
        for (i in 0 until samples) {
            val v = if (i % 2 == 0) amplitude else -amplitude
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun silence(ms: Int): ByteArray = ByteArray(16 * ms * 2)

    @Test fun `WAV 헤더 - 44바이트 RIFF WAVE fmt data`() {
        val pcm = tone(100)
        val wav = PcmAudio.wav(pcm)
        assertEquals(44 + pcm.size, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(wav, 12, 4, Charsets.US_ASCII))
        assertEquals("data", String(wav, 36, 4, Charsets.US_ASCII))
        // sample rate 16000 little-endian at offset 24
        val sr = (wav[24].toInt() and 0xFF) or ((wav[25].toInt() and 0xFF) shl 8)
        assertEquals(16000, sr)
        // data size at offset 40
        val ds = (wav[40].toInt() and 0xFF) or ((wav[41].toInt() and 0xFF) shl 8) or ((wav[42].toInt() and 0xFF) shl 16)
        assertEquals(pcm.size, ds)
    }

    @Test fun `RMS - 무음 0 · 신호 음량 · 100ms = 3200바이트`() {
        assertEquals(0.0, PcmAudio.rms(silence(100)), 0.001)
        assertTrue(PcmAudio.rms(tone(100)) > 3000.0)
        assertTrue(PcmAudio.silenceMs(100).size == 3200)
        assertEquals(PcmAudio.BYTES_PER_MS, 32)
    }

    @Test fun `VAD - 발화 중 0_7초 무음이면 종료 · 짧은 맞장구는 무시`() {
        val v = VadDetector(thresholdRms = 520.0, endSilenceMs = 700, minSpeechMs = 400, maxUtteranceMs = 12_000)
        assertEquals(VadDetector.Event.NONE, v.onFrame(100.0, 100))
        assertEquals(VadDetector.Event.SPEECH_START, v.onFrame(2000.0, 100))
        // 500ms 발화
        repeat(4) { assertEquals(VadDetector.Event.NONE, v.onFrame(2000.0, 100)) }
        // 600ms 무음 → 아직 끝 아님
        repeat(6) { assertEquals(VadDetector.Event.NONE, v.onFrame(50.0, 100)) }
        // 700ms 무음 → 종료
        assertEquals(VadDetector.Event.UTTERANCE_END, v.onFrame(50.0, 100))
        assertFalse(v.speaking)
        v.reset()
        // 배경 소음만 1초 → 발화 아님
        repeat(10) { assertEquals(VadDetector.Event.NONE, v.onFrame(200.0, 100)) }
        assertFalse(v.speaking)
        // 0.2초 맞장구 + 0.7초 무음 → 짧은 발화는 무시하고 초기화
        assertEquals(VadDetector.Event.SPEECH_START, v.onFrame(1500.0, 100))
        repeat(7) { assertEquals(VadDetector.Event.NONE, v.onFrame(50.0, 100)) }
        assertFalse(v.speaking)
        // 12초 최대 길이 → TOO_LONG
        v.reset()
        assertEquals(VadDetector.Event.SPEECH_START, v.onFrame(3000.0, 100))
        var last = VadDetector.Event.NONE
        for (i in 0 until 125) {
            val e = v.onFrame(3000.0, 100)
            if (e != VadDetector.Event.NONE) { last = e; break }
        }
        assertEquals(VadDetector.Event.TOO_LONG, last)
    }

    @Test fun `primeTurn - 재시작 때 마지막 턴 복원하되 상태는 IDLE`() {
        val m = TurnStateMachine()
        m.primeTurn("me")
        assertEquals("me", m.turn)
        assertEquals(TurnState.IDLE, m.state)
        assertFalse(m.micShouldBeOpen())
        m.handle(TurnEvent.START)
        assertEquals(TurnState.LISTEN_OTHER, m.state)
        m.primeTurn("other")
        assertEquals("other", m.turn)
    }
}
