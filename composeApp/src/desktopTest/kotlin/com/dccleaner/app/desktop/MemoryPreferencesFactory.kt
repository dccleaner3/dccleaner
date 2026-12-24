package com.dccleaner.app.desktop

import java.util.prefs.AbstractPreferences
import java.util.prefs.Preferences
import java.util.prefs.PreferencesFactory

/** 메모리에만 두는 Preferences. build.gradle.kts의 desktopTest가 쓴다. */
class MemoryPreferencesFactory : PreferencesFactory {
    override fun userRoot(): Preferences = root
    override fun systemRoot(): Preferences = root

    private class Node(parent: Node?, name: String) : AbstractPreferences(parent, name) {
        private val values = mutableMapOf<String, String>()
        override fun putSpi(key: String, value: String) { values[key] = value }
        override fun getSpi(key: String) = values[key]
        override fun removeSpi(key: String) { values.remove(key) }
        override fun removeNodeSpi() = Unit
        override fun keysSpi() = values.keys.toTypedArray()
        override fun childrenNamesSpi() = emptyArray<String>()
        override fun childSpi(name: String) = Node(this, name)
        override fun syncSpi() = Unit
        override fun flushSpi() = Unit
    }

    private companion object { val root = Node(null, "") }
}
