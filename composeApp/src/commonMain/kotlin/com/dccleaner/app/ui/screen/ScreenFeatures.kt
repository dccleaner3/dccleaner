package com.dccleaner.app.ui.screen

import com.dccleaner.app.platform.PlatformFamily
import com.dccleaner.app.platform.currentPlatform
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 플랫폼마다 쓸 수 있는 기능. 앱(안드로이드·PC)은 기본값(전부 씀) 그대로라 화면이 바뀌지 않는다.
 * 아이폰 사파리판(유저스크립트)은 사파리에서 돌 수 없는 것(댓글 자동 정리: 탭을 내리면 멈춘다)을 숨긴다.
 * 글을 열어 보는 조건과 갤창랭킹은 게시판 요청이 필요해 Userscripts 권한으로 돌 때만 보인다.
 */
class ScreenFeatures(
    /** 추천·댓글·조회 수 조건과 "내 글에 단 댓글만"(글을 열어 본다). */
    val postDetailConditions: Boolean = true,
    /** 글 제목·댓글 내용 정규식 조건. */
    val regexConditions: Boolean = true,
    /** 더보기의 "내 방명록에 기록 남기기". */
    val guestbookLog: Boolean = true,
    /** 더보기·로그인 화면의 방명록·반고닉 글 찾기와 다크 모드·문의하기·앱 정보. */
    val moreTools: Boolean = true,
    /** 더보기의 댓글 자동 정리. */
    val commentCleaner: Boolean = true,
    /** 더보기·로그인 화면·방명록 화면의 갤창랭킹. */
    val galleryRanking: Boolean = true,
    /** 있으면 아이디·비밀번호 로그인 칸 대신 이걸 그린다(아이폰은 디시 로그인 화면으로 보낸다). */
    val loginPrompt: (@Composable () -> Unit)? = null,
    /** 캡챠 화면 큰 버튼 글자와 그 위 안내·주의 줄(아이폰은 같은 탭에서 지우면 멈춰서 새 탭으로 연다). */
    val captchaGallogButton: String = "갤로그 열기",
    val captchaGuide: String = "PC 버전 갤로그에서 글·댓글 하나를 지워\u00A0주세요",
    /** PC는 버튼이 PC 갤로그를 열어 모바일 갤로그로 갈 일이 없다. */
    val captchaWarning: String? = "모바일 갤로그에서는 안 돼요".takeIf { currentPlatform.family == PlatformFamily.Android },
    /** 삭제 진행 카드의 "앱은 켜 두세요" 대신 보일 한 줄. */
    val keepOpenNote: String? = "다른 앱 써도 돼요 · 앱을 밀어 끄면 멈춰요".takeIf { currentPlatform.family == PlatformFamily.Android },
    /** [keepOpenNote] 아래 경고 글자색 한 줄(아이폰: 사파리를 떠나면 멈춘다). 일반 삭제가 도는 동안만. */
    val keepOpenWarning: String? = null,
    /** "어떻게 지울까요" 초고속 줄의 속도 뒤 설명. */
    val fastMethodDetail: String = "캡챠 자동",
    /** 제목 줄 오른쪽에 비워 둘 폭(아이폰은 그 자리에 닫기 버튼이 겹쳐 있다). */
    val headerEndInset: Dp = 0.dp,
    /**
     * 앱이 아니라 사파리 페이지에서 돈다: 앱을 전제한 말("앱을 꺼도"·"앱 대신")을 페이지 말로 바꾸고, 업데이트 확인 줄을 숨기고,
     * 카카오톡은 버튼을 누른 그 순간에만 연다(사파리는 누름 밖의 새 창을 막는다).
     */
    val inBrowser: Boolean = false,
    /** 있으면 업데이트를 누른 뒤 "설치했으면 새로고침해 주세요" 띠를 남기고 그 버튼이 이걸 부른다(아이폰: 페이지 새로고침). */
    val reloadPage: (() -> Unit)? = null,
    /** 있으면 디엠에서 로그인이 풀렸을 때 로그아웃 대신 이걸 부른다(아이폰: 디시 로그인 화면). */
    val relogin: (() -> Unit)? = null,
    /**
     * 있으면 디시콘([path])을 이걸로 그린다. 사파리는 디시콘 파일을 읽을 수 없지만(디시가 다른 사이트 읽기를 막음)
     * 페이지가 그림으로 띄우는 건 되어서, 아이폰은 이 자리 뒤에 페이지 그림을 깔아 보인다.
     */
    val pageDcconImage: (@Composable (path: String, description: String, modifier: Modifier) -> Unit)? = null
)

val LocalScreenFeatures = staticCompositionLocalOf { ScreenFeatures() }
