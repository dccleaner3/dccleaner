package com.dccleaner.app.desktop

import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest

internal class DesktopSingleInstanceLock private constructor(
    private val channel: FileChannel,
    private val lock: FileLock,
    private val root: File
) : AutoCloseable {
    @Volatile private var server: ServerSocket? = null

    /**
     * 두 번째로 실행하면 [signalRunningInstance]가 이 앱을 깨워 [onActivate]를 부른다(받는 스레드에서). 두 번째 실행이 받은 주소가 있으면 같이 온다.
     * 이 기기 안(루프백)의 임의 포트와 임의 토큰을 잠금 파일 옆에 적어 두고, 토큰이 맞는 연결만 받는다.
     * 실패해도 앱은 그대로 돈다(두 번째 실행이 창을 못 깨울 뿐).
     */
    fun listenForActivation(onActivate: (link: String?) -> Unit) {
        runCatching {
            val socket = ServerSocket(0, 4, InetAddress.getLoopbackAddress())
            val token = UUID.randomUUID().toString()
            writeOwnerOnly(File(root, ACTIVATE_FILE), "${socket.localPort} $token")
            server = socket
            val expected = token.toByteArray()
            Thread({
                while (!socket.isClosed) {
                    runCatching {
                        // 한 연결은 [READ_DEADLINE_MS] 안에 토큰과 짧은 주소 길이만큼만 읽고 닫는다(끝없이 보내거나 늦게 보내는 연결이 메모리·받는 스레드를 잡지 못하게).
                        socket.accept().use { client -> received(client, expected)?.let { onActivate(it.ifEmpty { null }) } }
                    }
                }
            }, "dccleaner-activation").apply { isDaemon = true }.start()
        }
    }

    /** 토큰이 맞으면 뒤에 붙은 주소(없으면 빈 글), 틀리면 null. */
    private fun received(client: Socket, expected: ByteArray): String? {
        val deadline = System.nanoTime() + READ_DEADLINE_MS * 1_000_000
        val buffer = ByteArray(expected.size + 1 + MAX_LINK + 1)
        var size = 0
        val input = client.getInputStream()
        while (size < buffer.size) {
            val leftMs = (deadline - System.nanoTime()) / 1_000_000
            if (leftMs <= 0) return null
            client.soTimeout = leftMs.toInt()
            val read = input.read(buffer, size, buffer.size - size)
            if (read < 0) break
            size += read
            if (buffer[size - 1] == '\n'.code.toByte()) break
        }
        if (size > 0 && buffer[size - 1] == '\n'.code.toByte()) size--
        else if (size == buffer.size) return null
        if (size > expected.size && buffer[expected.size] != ' '.code.toByte()) return null
        if (!MessageDigest.isEqual(buffer.copyOf(minOf(size, expected.size)), expected)) return null
        return String(buffer, expected.size, size - expected.size).trim()
    }

    /** 토큰을 이 사용자만 읽게 적는다(POSIX). Windows는 사용자별 AppData 폴더 권한에 맡긴다. */
    private fun writeOwnerOnly(file: File, text: String) {
        val temp = File(file.parentFile, "${file.name}.tmp").toPath()
        Files.deleteIfExists(temp)
        if ("posix" in FileSystems.getDefault().supportedFileAttributeViews()) {
            Files.createFile(temp, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
        }
        Files.write(temp, text.toByteArray())
        Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    override fun close() {
        server?.let { runCatching { it.close() } }
        runCatching { File(root, ACTIVATE_FILE).delete() }
        runCatching { lock.release() }
        channel.close()
    }

    companion object {
        fun tryAcquire(root: File = DesktopPaths.appDataDir): DesktopSingleInstanceLock? {
            if (!root.exists() && !root.mkdirs()) {
                error("Could not create ${root.absolutePath}")
            }
            val channel = FileChannel.open(
                File(root, "dccleaner.lock").toPath(),
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE
            )
            val lock = try {
                channel.tryLock()
            } catch (_: OverlappingFileLockException) {
                null
            }
            if (lock == null) {
                channel.close()
                return null
            }
            return DesktopSingleInstanceLock(channel, lock, root)
        }

        /** 이미 켜진 앱에 창을 앞으로 가져오라고 알린다. 파일이 없거나 낡았거나 연결이 안 되면 false(조용히 끝낸다). */
        fun signalRunningInstance(root: File = DesktopPaths.appDataDir, link: String? = null): Boolean = runCatching {
            val (port, token) = File(root, ACTIVATE_FILE).readText().trim().split(" ", limit = 2)
            Socket().use { socket ->
                socket.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port.toInt()), 1_000)
                socket.getOutputStream().write((token + link?.let { " $it" }.orEmpty() + "\n").toByteArray())
                socket.getOutputStream().flush()
            }
            true
        }.getOrDefault(false)

        private const val ACTIVATE_FILE = "dccleaner.activate"
        private const val MAX_LINK = 100
        private const val READ_DEADLINE_MS = 1_000L
    }
}
