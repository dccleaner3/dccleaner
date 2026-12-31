package com.dccleaner.app.desktop

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.win32.StdCallLibrary

private interface Advapi32 : StdCallLibrary {
    /** 키가 없으면 만들어 값을 적는다. */
    fun RegSetKeyValueW(key: Pointer, subKey: WString, name: WString?, type: Int, data: ByteArray, size: Int): Int
}

/** 윈도우에서 dccleaner:// 주소(디엠 초대 링크)를 이 앱이 열게 한다. 맥은 앱 꾸러미(Info.plist)에 적혀 있다. 못 적어도 앱은 그대로 돈다. */
internal fun registerInviteLinks() {
    // 개발 중에 실행한 것은 java.exe라 적지 않는다.
    val app = System.getProperty("jpackage.app-path")?.takeIf { System.getProperty("os.name").startsWith("Windows") } ?: return
    runCatching {
        val registry = Native.load("advapi32", Advapi32::class.java)
        val currentUser = Pointer.createConstant(0x80000001.toInt().toLong())
        fun set(key: String, name: String?, value: String) {
            val data = (value + "\u0000").toByteArray(Charsets.UTF_16LE)
            registry.RegSetKeyValueW(currentUser, WString("Software\\Classes\\dccleaner$key"), name?.let(::WString), REG_SZ, data, data.size)
        }
        set("", null, "URL:DCCleaner")
        set("", "URL Protocol", "")
        set("\\shell\\open\\command", null, "\"$app\" \"%1\"")
    }
}

private const val REG_SZ = 1
