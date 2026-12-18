package com.dccleaner.app.ui.shared

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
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
        textWithLink(text, "자세히", helpPage(page), uiColors),
        style = MaterialTheme.typography.bodyMedium,
        color = uiColors.textSecondary,
        modifier = modifier.padding(start = 4.dp, bottom = 4.dp)
    )
}

/** [text] 끝에 [url]로 가는 작은 링크 [label]을 붙인다(열기는 LocalUriHandler, 아이폰판은 새 탭). 링크 글자는 줄에서 끊지 않는다. */
fun textWithLink(text: String, label: String, url: String, uiColors: UiColors): AnnotatedString = buildAnnotatedString {
    append(text.keepWords())
    append(" ")
    withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = uiColors.primary, fontWeight = FontWeight.Medium)))) {
        append(label.replace(' ', '\u00A0').keepWords())
    }
}

/**
 * 안내·오류 글 아래 따로 두는 링크 한 줄. 오류 끝에 붙이면 오류의 일부처럼 읽혀서 나눈다.
 * 글자는 위에서 5dp 띄우고, 누르는 곳은 링크 글자 폭 × 최소 48dp 높이.
 */
@Composable
fun HelpLinkLine(label: String, url: String, uiColors: UiColors, modifier: Modifier = Modifier) {
    val uriHandler = LocalUriHandler.current
    Box(modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { uriHandler.openUri(url) }) {
        Text(label.keepWords(), style = MaterialTheme.typography.bodySmall, color = uiColors.primary,
            fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 5.dp))
    }
}
