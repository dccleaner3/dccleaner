package com.dccleaner.app.dm

import kotlin.test.Test

class DmCryptoVectorsTest {
    @Test fun theAppMakesTheAgreedBytes() = DmVectors.check(DesktopDmCurve)
}
