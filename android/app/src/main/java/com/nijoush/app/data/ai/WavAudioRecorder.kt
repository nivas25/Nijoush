package com.nijoush.app.data.ai

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.sqrt

/**
 * Records crisp 16 kHz, 16-bit mono PCM WAV audio for on-device Gemma 4 E2B audio inference.
 */
class WavAudioRecorder {
    private var recorder: AudioRecord? = null
    private var recordThread: Thread? = null
    @Volatile private var recording = false
    private var pcmBuffer = ByteArrayOutputStream()
    private var targetFile: File? = null

    @SuppressLint("MissingPermission")
    fun start(
        outFile: File,
        onRms: (Float) -> Unit,
    ): Boolean {
        val sampleRate = 16_000
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(4096)

        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuf * 2,
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return false
        }

        targetFile = outFile
        pcmBuffer = ByteArrayOutputStream()
        recorder = rec
        recording = true
        rec.startRecording()

        recordThread = thread(start = true, name = "nijoush-wav-rec") {
            val shortBuf = ShortArray(minBuf / 2)
            val byteBuf = ByteBuffer.allocate(shortBuf.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            while (recording) {
                val read = rec.read(shortBuf, 0, shortBuf.size)
                if (read > 0) {
                    var sumSq = 0.0
                    byteBuf.clear()
                    for (i in 0 until read) {
                        val s = shortBuf[i]
                        sumSq += s * s.toDouble()
                        byteBuf.putShort(s)
                    }
                    synchronized(pcmBuffer) {
                        pcmBuffer.write(byteBuf.array(), 0, read * 2)
                    }
                    val rms = sqrt(sumSq / read) / 12_000.0
                    onRms(rms.toFloat().coerceIn(0.05f, 1.0f))
                }
            }
        }
        return true
    }

    fun stopAndWriteWav(): File? {
        recording = false
        runCatching { recordThread?.join(500) }
        recordThread = null
        runCatching {
            recorder?.stop()
            recorder?.release()
        }
        recorder = null

        val outFile = targetFile ?: return null
        val pcmBytes = synchronized(pcmBuffer) { pcmBuffer.toByteArray() }
        if (pcmBytes.size < 3200) return null

        writeWavFile(outFile, pcmBytes, sampleRate = 16_000, channels = 1, bitsPerSample = 16)
        return outFile
    }

    private fun writeWavFile(
        outFile: File,
        pcmData: ByteArray,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int,
    ) {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + pcmData.size)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort((channels * bitsPerSample / 8).toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcmData.size)
        }.array()

        FileOutputStream(outFile).use { fos ->
            fos.write(header)
            fos.write(pcmData)
        }
    }
}
