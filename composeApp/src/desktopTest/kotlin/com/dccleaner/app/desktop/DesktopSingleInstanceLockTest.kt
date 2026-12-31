package com.dccleaner.app.desktop

import java.io.File
import java.net.InetAddress
import java.net.Socket
import java.nio.file.Files
import java.nio.file.FileSystems
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopSingleInstanceLockTest {
    @Test fun secondLaunchWakesTheRunningApp() {
        val root = Files.createTempDirectory("dccleaner-lock").toFile()
        try {
            val woke = CountDownLatch(1)
            DesktopSingleInstanceLock.tryAcquire(root)!!.use { lock ->
                lock.listenForActivation { woke.countDown() }
                assertNull(DesktopSingleInstanceLock.tryAcquire(root))
                assertTrue(DesktopSingleInstanceLock.signalRunningInstance(root))
                assertTrue(woke.await(5, TimeUnit.SECONDS))
            }
            // 닫으면 주소 파일을 지워, 다음 실행이 낡은 주소로 보내지 않는다.
            assertFalse(DesktopSingleInstanceLock.signalRunningInstance(root))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun aLinkGivenToTheSecondRunReachesTheFirst() {
        val root = Files.createTempDirectory("dccleaner-lock").toFile()
        try {
            val links = java.util.concurrent.LinkedBlockingQueue<String>()
            DesktopSingleInstanceLock.tryAcquire(root)!!.use { lock ->
                lock.listenForActivation { links += it ?: "없음" }
                for (link in listOf("dccleaner://dm/sample00", "dccleaner://dm/" + "a".repeat(85))) {
                    assertTrue(DesktopSingleInstanceLock.signalRunningInstance(root, link)); assertEquals(link, links.poll(5, TimeUnit.SECONDS))
                }
                assertTrue(DesktopSingleInstanceLock.signalRunningInstance(root)); assertEquals("없음", links.poll(5, TimeUnit.SECONDS))
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun staleOrWrongAddressIsIgnored() {
        val root = Files.createTempDirectory("dccleaner-lock").toFile()
        try {
            val woke = CountDownLatch(1)
            DesktopSingleInstanceLock.tryAcquire(root)!!.use { lock ->
                lock.listenForActivation { woke.countDown() }
                val file = File(root, "dccleaner.activate")
                val port = file.readText().substringBefore(' ')
                file.writeText("$port wrong-token")
                DesktopSingleInstanceLock.signalRunningInstance(root)
                assertFalse(woke.await(1, TimeUnit.SECONDS))
                file.writeText("garbage")
                assertFalse(DesktopSingleInstanceLock.signalRunningInstance(root))
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun oversizedOrSlowInputIsDroppedAndValidTokenStillWakes() {
        val root = Files.createTempDirectory("dccleaner-lock").toFile()
        try {
            val woke = CountDownLatch(1)
            DesktopSingleInstanceLock.tryAcquire(root)!!.use { lock ->
                lock.listenForActivation { woke.countDown() }
                val file = File(root, "dccleaner.activate")
                if ("posix" in FileSystems.getDefault().supportedFileAttributeViews()) {
                    assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath())))
                }
                val (port, token) = file.readText().split(" ", limit = 2)
                val loopback = InetAddress.getLoopbackAddress()

                // 맞는 토큰 뒤에 끝없이 이어 보내도 깨우지 않고 연결을 끊는다(메모리를 계속 쌓지 않음).
                Socket(loopback, port.toInt()).use { socket ->
                    val junk = ByteArray(64 * 1024) { 'x'.code.toByte() }
                    val cut = runCatching {
                        socket.getOutputStream().write(token.toByteArray())
                        repeat(1_000) { socket.getOutputStream().write(junk) }
                    }.isFailure
                    assertTrue(cut, "server should close an oversized connection")
                }
                assertFalse(woke.await(300, TimeUnit.MILLISECONDS))

                // 아무것도 안 보내고 붙잡고 있는 연결은 정해진 시간 안에 닫힌다.
                val slow = Socket(loopback, port.toInt())
                slow.soTimeout = 5_000
                val started = System.nanoTime()
                assertEquals(-1, slow.getInputStream().read())
                assertTrue((System.nanoTime() - started) / 1_000_000 < 3_000)
                slow.close()

                // 느린 연결이 열려 있어도 맞는 토큰은 곧 깨운다.
                Socket(loopback, port.toInt()).use {
                    assertTrue(DesktopSingleInstanceLock.signalRunningInstance(root))
                    assertTrue(woke.await(5, TimeUnit.SECONDS))
                }
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
