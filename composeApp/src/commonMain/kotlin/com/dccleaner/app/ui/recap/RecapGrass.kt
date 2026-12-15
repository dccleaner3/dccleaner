package com.dccleaner.app.ui.recap

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dccleaner.app.recap.MyRecap
import com.dccleaner.app.recap.recapGrass

/** 단계별 흰색 농도(0=안 쓴 날은 아주 옅게). 카드 그라데이션 위에 칠한다. */
private val GRASS_ALPHA = floatArrayOf(0.14f, 0.38f, 0.6f, 0.82f, 1f)

/**
 * 1년 잔디: 가로가 주, 세로가 월~일. 판은 그해 1년이고 오늘 뒤는 비운다.
 * 폰 폭(카드 안 약 270dp)에 53주가 들어가야 해서 칸 사이를 열 폭의 1/5(1~2dp)로만 두고 칸을 키운다.
 */
@Composable
internal fun RecapGrassChart(r: MyRecap) {
    val grass = remember(r.daily, r.from, r.to) { recapGrass(r.daily, r.from, r.to) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val col = maxWidth / grass.weeks
        val gap = (col * 0.2f).coerceIn(1.dp, 2.dp)
        Column {
            Canvas(Modifier.fillMaxWidth().height(col * 7 - gap).semantics { contentDescription = "잔디 달력" }) {
                val step = col.toPx()
                val side = step - gap.toPx()
                val corner = CornerRadius(side * 0.25f)
                grass.cells.forEach {
                    drawRoundRect(Color.White.copy(alpha = GRASS_ALPHA[it.level]), Offset(it.week * step, it.weekday * step), Size(side, side), corner)
                }
            }
            Box(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                val label = MaterialTheme.typography.labelSmall
                val tint = Color.White.copy(alpha = 0.8f)
                Text("1월", style = label, color = tint)
                Text("12월", style = label, color = tint, modifier = Modifier.align(Alignment.CenterEnd))
            }
        }
    }
}
