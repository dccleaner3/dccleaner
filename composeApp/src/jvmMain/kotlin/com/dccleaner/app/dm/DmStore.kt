package com.dccleaner.app.dm

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** 계정마다 대화 파일 하나를 AES-256-GCM으로 잠가 둔다. 파일 키([key])는 운영체제 보안 저장소에 있다. */
class DmStore(internal val dir: File, loadKey: () -> ByteArray) : DmStorage {
    // 저장할 때마다 보안 저장소를 열지 않는다. 실패하면 다음에 다시 읽는다.
    private val key by lazy(loadKey)
    private fun file(account: String) = File(dir, "dm_" + sha256(account.encodeToByteArray()).copyOf(12).b64() + ".bin")

    /** 파일이 없으면 처음 상태. 있는데 못 열면 던진다(빈 대화로 덮어쓰지 않게). */
    override fun load(account: String): DmState {
        val file = file(account)
        if (!file.exists()) return DmState()
        val bytes = file.readBytes()
        if (bytes.size < 28) throw IOException("dm file")
        val plain = gcmOpen(key, bytes.copyOf(12), account.encodeToByteArray(), bytes.copyOfRange(12, bytes.size))
        return decodeDmState(plain.decodeToString())
    }

    override fun save(account: String, state: DmState) {
        dir.mkdirs()
        val nonce = randomBytes(12)
        val target = file(account)
        val temp = File(dir, target.name + ".tmp")
        val sealed = nonce + gcmSeal(key, nonce, account.encodeToByteArray(), encodeDmState(state).encodeToByteArray())
        // 전원이 꺼져도 빈 파일이 남지 않게 디스크까지 쓴 뒤 바꾼다.
        FileOutputStream(temp).use { it.write(sealed); it.fd.sync() }
        Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    override fun delete(account: String) { Files.deleteIfExists(file(account).toPath()) }
}
