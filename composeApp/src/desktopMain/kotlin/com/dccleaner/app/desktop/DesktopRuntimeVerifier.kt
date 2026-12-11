package com.dccleaner.app.desktop

import java.nio.file.Files
import java.util.UUID

internal fun verifyPackagedStorageRuntime() {
    if (credentialStorageSupported()) DesktopCredentialStore()
    if (System.getProperty("os.name").lowercase().contains("win")) {
        val backend = WindowsCredentialBackend()
        val name = "runtime-verifier-${UUID.randomUUID()}"
        try {
            backend.write(name, "한글-test")
            check(backend.read(name) == "한글-test") { "Windows credential round trip failed" }
        } finally {
            backend.delete(name)
        }
        check(backend.read(name) == null) { "Windows credential deletion failed" }
    }
    val root = Files.createTempDirectory("dccleaner-packaged-runtime").toFile()
    try {
        val file = java.io.File(root, "gallery_selection.properties")
        DesktopGallerySelectionStore(file).save("Runtime-Verifier", "posting", listOf("gallery", "갤러리"))
        check(DesktopGallerySelectionStore(file).get("runtime-verifier", "posting") == listOf("gallery", "갤러리")) {
            "Packaged runtime could not restore a saved gallery selection"
        }
        println("DESKTOP_RUNTIME_RESTORE_OK")
    } finally {
        root.deleteRecursively()
    }
}
