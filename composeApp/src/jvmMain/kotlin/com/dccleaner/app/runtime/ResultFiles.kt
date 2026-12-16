package com.dccleaner.app.runtime

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * 오래 걸려 얻은 결과(리캡·갤창랭킹·반고닉 글 찾기)와 방명록 초안을 앱이 꺼져도 남게 두는 곳(사용자 2026-12-11).
 * 이 기기에만 두고 서버로 보내지 않는다(PRIVACY.md). 안드로이드는 noBackupFilesDir 아래라 기기 백업에서 빠진다.
 * 플랫폼이 앱을 켤 때 [dir]를 정한다(안드로이드 DccleanerSession, PC DesktopApp). 정해지기 전이면 읽기·쓰기는 아무것도 하지 않는다.
 */
actual object ResultFiles {
    @Volatile var dir: File? = null

    /** 계정마다 따로 두는 파일 이름(아이디는 소문자, 파일 이름에 못 쓰는 글자는 _). */
    actual fun forAccount(kind: String, userId: String): String =
        kind + "_" + userId.lowercase().replace(Regex("[^a-z0-9_-]"), "_") + ".json"

    actual fun exists(name: String): Boolean = runCatching { dir?.let { File(it, name).isFile } == true }.getOrDefault(false)

    actual fun read(name: String): String? = runCatching {
        dir?.let { File(it, name) }?.takeIf { it.isFile }?.readText()
    }.getOrNull()

    /** 다 쓴 뒤 바꿔 끼워, 쓰다 꺼져도 앞 파일이 반쯤 덮이지 않는다. 실패하면 false(결과는 화면에 그대로 있다). */
    @Synchronized
    actual fun write(name: String, text: String): Boolean = runCatching {
        val folder = dir ?: return false
        folder.mkdirs()
        val tmp = File(folder, "$name.tmp")
        tmp.writeText(text)
        val target = File(folder, name)
        // 한 번에 바꿔 끼운다(윈도우도 앞 파일을 지우지 않고 덮어써, 그 사이에 꺼져도 둘 중 하나는 남는다).
        // 한 번에 바꾸기를 못 하는 파일 시스템일 때만 보통 옮기기로(다른 실패에 앞 파일을 먼저 지우는 길로 가지 않게).
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: AtomicMoveNotSupportedException) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        true
    }.getOrDefault(false)

    @Synchronized
    actual fun delete(name: String) {
        // 옮기다 남은 임시 파일도 같이(로그아웃 뒤 결과가 기기에 남지 않게).
        runCatching { dir?.let { File(it, name).delete(); File(it, "$name.tmp").delete() } }
    }

    @Synchronized
    actual fun list(prefix: String): List<String> = runCatching {
        dir?.listFiles { f -> f.isFile && f.name.startsWith(prefix) && !f.name.endsWith(".tmp") }?.map { it.name }?.sorted()
    }.getOrNull().orEmpty()

    /** [prefix]로 시작하는 파일을 모두 지운다(로그아웃 때 그 기능의 계정별 결과를 지우는 데 쓴다). */
    @Synchronized
    actual fun deleteAll(prefix: String) {
        runCatching { dir?.listFiles { f -> f.name.startsWith(prefix) }?.forEach { it.delete() } }
    }
}
