/*
 * «لوحتي» fork addition, adapted from the reference «لوحتي» app.
 * FlorisBoard is licensed under the Apache License, Version 2.0.
 */

package dev.patrickgold.florisboard.lawhati

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.File
import java.io.RandomAccessFile

/** Records mono 16 kHz PCM into a WAV file (audio/wav — accepted inline by
 *  the Gemini API). ~32 KB/s, so the 2-minute cap stays under 4 MB.
 *  Caller must hold RECORD_AUDIO permission. The file lives in cacheDir and
 *  is deleted by the caller after transcription; nothing is kept. */
class LawhatiVoiceRecorder {
    private var rec: AudioRecord? = null
    private var thread: Thread? = null
    @Volatile private var running = false
    private var outFile: File? = null
    @Volatile private var dataBytes = 0L

    companion object { const val SAMPLE_RATE = 16000 }

    @SuppressLint("MissingPermission") // checked by caller before start()
    fun start(file: File): Boolean {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return false
        val r = try {
            AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                .setAudioFormat(AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build())
                .setBufferSizeInBytes(maxOf(minBuf, SAMPLE_RATE)) // ~0.5 s
                .build()
        } catch (e: Exception) { return false }
        if (r.state != AudioRecord.STATE_INITIALIZED) { r.release(); return false }
        outFile = file
        dataBytes = 0
        rec = r
        running = true
        thread = Thread {
            var raf: RandomAccessFile? = null
            try {
                raf = RandomAccessFile(file, "rw")
                raf.setLength(0)
                raf.write(ByteArray(44)) // WAV header placeholder, patched on stop
                val buf = ByteArray(3200)
                r.startRecording()
                while (running) {
                    val n = r.read(buf, 0, buf.size)
                    if (n > 0) { raf.write(buf, 0, n); dataBytes += n }
                    else if (n < 0) break
                }
            } catch (e: Exception) {
                // fall through; stop() will see a short/empty file
            } finally {
                try { raf?.close() } catch (e: Exception) { }
            }
        }.apply { isDaemon = true; start() }
        return true
    }

    /** Stops and returns the WAV file, or null if too short / failed. */
    fun stop(): File? {
        val f = outFile ?: return null
        finish()
        // require at least ~0.25 s of audio
        if (dataBytes < SAMPLE_RATE / 2) { f.delete(); return null }
        return try {
            RandomAccessFile(f, "rw").use { raf ->
                raf.seek(0)
                raf.write(wavHeader(dataBytes))
            }
            f
        } catch (e: Exception) { f.delete(); null }
    }

    fun cancel() {
        val f = outFile
        finish()
        f?.delete()
    }

    private fun finish() {
        running = false
        try { rec?.stop() } catch (e: Exception) { }
        try { thread?.join(1500) } catch (e: Exception) { }
        try { rec?.release() } catch (e: Exception) { }
        rec = null; thread = null
    }

    private fun wavHeader(dataLen: Long): ByteArray {
        val h = ByteArray(44)
        fun putStr(off: Int, s: String) { s.toByteArray(Charsets.US_ASCII).copyInto(h, off) }
        fun put32(off: Int, v: Long) { for (i in 0..3) h[off + i] = (v shr (8 * i)).toByte() }
        fun put16(off: Int, v: Int) { for (i in 0..1) h[off + i] = (v shr (8 * i)).toByte() }
        putStr(0, "RIFF"); put32(4, 36 + dataLen); putStr(8, "WAVE")
        putStr(12, "fmt "); put32(16, 16); put16(20, 1) // PCM
        put16(22, 1) // mono
        put32(24, SAMPLE_RATE.toLong())
        put32(28, (SAMPLE_RATE * 2).toLong()) // byte rate
        put16(32, 2) // block align
        put16(34, 16) // bits per sample
        putStr(36, "data"); put32(40, dataLen)
        return h
    }
}
