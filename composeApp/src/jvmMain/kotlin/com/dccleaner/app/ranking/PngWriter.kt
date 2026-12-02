package com.dccleaner.app.ranking

import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/**
 * 줄을 받는 대로 압축해 [out]에 쓰는 PNG(8비트 RGB) 작성기. 이미지 전체를 메모리에 두지 않는다.
 * 플랫폼 인코더는 비트맵을 통째로 받아서 긴 이미지에 쓸 수 없다. 줄은 위에서부터 [writeRow]로 넣고 끝나면 [finish]를 부른다.
 */
internal class PngWriter(out: OutputStream, private val width: Int, height: Int) : Closeable {
    private val output = DataOutputStream(out)
    private val deflater = Deflater()
    private val pixels = DeflaterOutputStream(BufferedOutputStream(ChunkStream(), BUFFER_BYTES), deflater, BUFFER_BYTES)
    private var previous = ByteArray(width * 3)
    private var current = ByteArray(width * 3)
    private val filtered = ByteArray(1 + width * 3).also { it[0] = FILTER_UP }

    init {
        output.write(SIGNATURE)
        val header = java.nio.ByteBuffer.allocate(13).putInt(width).putInt(height)
            .put(8).put(COLOR_RGB).put(0).put(0).put(0).array()
        writeChunk("IHDR", header, 0, header.size)
    }

    /** [row]는 ARGB 픽셀 [width]개. 투명도는 버린다(랭킹 이미지는 불투명하다). */
    fun writeRow(row: IntArray) {
        for (x in 0 until width) {
            val pixel = row[x]
            current[x * 3] = (pixel shr 16).toByte()
            current[x * 3 + 1] = (pixel shr 8).toByte()
            current[x * 3 + 2] = pixel.toByte()
        }
        // 위 줄과의 차이만 남긴다. 같은 배경과 행이 이어지는 이미지라 대부분 0이 되어 잘 압축된다.
        for (i in current.indices) filtered[i + 1] = (current[i] - previous[i]).toByte()
        pixels.write(filtered)
        previous = current.also { current = previous }
    }

    fun finish() {
        pixels.finish()
        pixels.flush()
        writeChunk("IEND", ByteArray(0), 0, 0)
        output.flush()
    }

    override fun close() = deflater.end()

    private fun writeChunk(type: String, data: ByteArray, offset: Int, length: Int) {
        val name = type.toByteArray(Charsets.US_ASCII)
        val crc = CRC32().apply { update(name); update(data, offset, length) }
        output.writeInt(length)
        output.write(name)
        output.write(data, offset, length)
        output.writeInt(crc.value.toInt())
    }

    /** 압축된 바이트를 IDAT 청크로 감싼다. */
    private inner class ChunkStream : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) = writeChunk("IDAT", b, off, len)
    }

    private companion object {
        const val BUFFER_BYTES = 1 shl 16
        const val FILTER_UP: Byte = 2
        const val COLOR_RGB: Byte = 2
        val SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    }
}

private const val STALE_PART_MILLIS = 60 * 60_000L

/** [target]에 다 쓴 뒤에만 나타나게 임시 파일에 쓰고 이름을 바꾼다. 실패하면 임시 파일을 지우고 예전 파일은 그대로 둔다. */
internal fun writeFileSafely(target: File, write: (OutputStream) -> Unit) {
    // 강제 종료로 남은 임시 파일을 치운다. 진행 중인 저장은 건드리지 않게 오래된 것만 지운다.
    val staleBefore = System.currentTimeMillis() - STALE_PART_MILLIS
    target.parentFile?.listFiles { file -> file.name.endsWith(".part") && file.lastModified() < staleBefore }?.forEach(File::delete)
    // 저장이 겹쳐도 서로 지우지 않게 이름을 그때그때 만든다. 앱을 닫으면 되도록 지운다.
    val part = File.createTempFile(target.name, ".part", target.parentFile).apply { deleteOnExit() }
    try {
        part.outputStream().buffered().use { write(it) }
        Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
    } catch (e: Throwable) {
        part.delete()
        throw e
    }
}
