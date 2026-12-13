package com.dccleaner.app.ui.screen

import androidx.compose.foundation.layout.width
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import androidx.compose.foundation.layout.Box
import com.dccleaner.app.model.dccleanerUiColors
import kotlin.test.Test
import kotlin.test.assertEquals

/** 로그인 화면 "로그인 없이 쓰기" 타일: 리캡 기간엔 리캡이 맨 위 한 줄, 그 아래(기간 밖엔 맨 위) 갤창랭킹·반고닉 두 타일. 누른 타일의 화면을 연다. */
@OptIn(ExperimentalComposeUiApi::class)
class NoLoginToolsSectionTest {
    private fun tapAt(x: Float, y: Float, recap: Boolean, fontScale: Float = 1f): String {
        var opened = ""
        ImageComposeScene(width = 360, height = 400, density = Density(1f, fontScale)) {
            Box(Modifier.width(360.dp)) {
                NoLoginToolsSection(dccleanerUiColors(false), null, { opened = "ranking" }, null, { opened = "userPosts" },
                    onOpenRecap = if (recap) ({ opened = "recap" }) else null)
            }
        }.use { s ->
            s.render()
            val at = Offset(x, y)
            s.sendPointerEvent(PointerEventType.Press, at, type = PointerType.Touch)
            s.render()
            s.sendPointerEvent(PointerEventType.Release, at, type = PointerType.Touch)
            s.render()
        }
        return opened
    }

    @Test fun recapSeasonPutsRecapFirst() {
        // 묶음 제목(약 30) 아래 리캡 한 줄(56), 그 아래 두 타일.
        assertEquals("recap", tapAt(300f, 58f, recap = true))
        assertEquals("ranking", tapAt(80f, 122f, recap = true))
        assertEquals("userPosts", tapAt(280f, 122f, recap = true))
    }

    @Test fun offSeasonHidesRecap() {
        assertEquals("ranking", tapAt(80f, 58f, recap = false))
        assertEquals("userPosts", tapAt(280f, 58f, recap = false))
    }

    @Test fun largeFontStacksTheTwoTools() {
        // 큰 글씨: 리캡 아래 갤창랭킹·반고닉이 한 줄씩(같은 높이의 오른쪽 끝을 누르면 위 줄만 갤창랭킹).
        assertEquals("ranking", tapAt(300f, 135f, recap = true, fontScale = 1.3f))
        assertEquals("userPosts", tapAt(300f, 200f, recap = true, fontScale = 1.3f))
    }
}
