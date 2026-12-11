package com.dccleaner.app.ui.card

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.dccleaner.app.runtime.GallogWork
import kotlinx.coroutines.delay

@Composable
actual fun gallogBlockedMinutes(): Int? {
    val until by GallogWork.blockedUntil.collectAsState()
    var minutes by remember { mutableStateOf(GallogWork.blockedMinutesLeft()) }
    LaunchedEffect(until) {
        while (true) {
            minutes = GallogWork.blockedMinutesLeft() ?: break
            delay(15_000)
        }
        minutes = null
    }
    return minutes
}
