package com.dccleaner.app.ui.recap

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.dccleaner.app.model.UiColors

/**
 * 더보기의 내 디시 리캡. 갤로그 읽기·이미지 저장이 JVM·플랫폼 기능이라 jvmMain에서 구현한다.
 * [accountCounts]는 지금 계정에 남은 (글, 댓글) 수로, 소개 화면의 예상 시간에 쓴다.
 * [fitHeight]는 이 화면 맨 위부터 보이는 칸 아래까지의 높이. 카드·요약의 아래 버튼을 스크롤 없이 이 안에 둔다(모르면 Unspecified).
 * [onLogout]은 로그인이 풀려 못 만들었을 때의 "로그아웃하고 다시 로그인" 버튼(더보기의 로그아웃과 같은 확인을 거친다).
 */
@Composable
expect fun MyRecapContent(
    uiColors: UiColors,
    nickname: String,
    accountCounts: Pair<Int, Int>,
    onLogout: () -> Unit,
    fitHeight: Dp = Dp.Unspecified,
    modifier: Modifier = Modifier,
    /** 로그인 전: 갤로그 주소·식별코드를 넣어 그 공개 갤로그로 만든다. */
    guest: Boolean = false,
    /** 로그인 전 "로그인하고 만들기": 로그인 화면으로 가고, 그 길로 로그인하면 리캡으로 돌아온다. */
    onLogin: () -> Unit = {}
)

/** 로그아웃하면 만들던 것과 결과를 지운다. */
expect fun clearMyRecap()

/** 로그인한 계정과 다른 계정의 리캡(만드는 중·결과)은 지운다. 로그인이 저절로 풀렸다가 다른 계정으로 들어온 경우. */
expect fun keepMyRecapOnlyFor(userId: String)

/** 이 계정의 초고속 작업이 돌거나 정산 중인지 리캡에 알린다. 그동안 리캡은 목록 읽기를 멈추고 기다린다. */
expect fun setMyRecapFastBusy(busy: Boolean)

/** 로그아웃·앱 닫기 확인에 알릴 것: 만드는 중이면 RUNNING, 결과가 있으면 RESULT. */
expect fun myRecapWork(): com.dccleaner.app.ui.dialog.SubpageWork

/** 더보기 줄에 띄울 진행 상태. 만드는 중이 아니면 null. */
@Composable
expect fun myRecapBadge(): String?

/** 더보기에 리캡 줄을 보일지: 해마다 12월 1일~1월 10일(기기 날짜), 또는 기간이 끝났어도 만드는 중일 때. */
@Composable
expect fun myRecapVisible(): Boolean
