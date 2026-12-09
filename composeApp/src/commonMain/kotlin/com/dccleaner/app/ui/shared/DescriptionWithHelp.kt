package com.dccleaner.app.ui.shared

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ui.dialog.keepWords

/** 사용 안내 사이트(docs/, GitHub Pages). 페이지는 .html로 열린다. */
const val HELP_SITE = "https://dccleaner3.github.io/dccleaner"

/** 기능 안내 페이지 주소. [page]는 docs/의 파일 이름(확장자 없이). */
fun helpPage(page: String) = "$HELP_SITE/$page.html"

/** 기능 화면 맨 위 설명 한 줄. 끝에 그 기능 안내 페이지로 가는 작은 "자세히"를 붙인다(열기는 LocalUriHandler). */
@Composable
fun DescriptionWithHelp(text: String, page: String, uiColors: UiColors, modifier: Modifier = Modifier) {
    Text(
        buildAnnotatedString {
            append(text.keepWords())
            append(" ")
            withLink(LinkAnnotation.Url(helpPage(page), TextLinkStyles(SpanStyle(color = uiColors.primary, fontWeight = FontWeight.Medium)))) {
                append("자세히".keepWords())
            }
        },
        style = MaterialTheme.typography.bodyMedium,
        color = uiColors.textSecondary,
        modifier = modifier.padding(start = 4.dp, bottom = 4.dp)
    )
}
