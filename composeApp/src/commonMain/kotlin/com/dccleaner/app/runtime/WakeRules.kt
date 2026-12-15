package com.dccleaner.app.runtime

/**
 * Android 서비스가 폰을 깨워 둘지(CPU가 잠들지 않게). 삭제는 캡챠 창을 기다리는 동안만 빼고, 방명록은 보내는 동안,
 * 댓글 자동 정리는 방금 쓴 글을 지켜본 지 [COMMENT_WAKE_MILLIS] 안일 때만 필요하다. 그 밖엔 새 글을 썼는지만 보거나
 * 오래 지켜보는 글을 폰이 깨어 있을 때만 확인한다(글은 화면을 켜고 쓰니 잠든 동안 새 글을 놓치지 않는다, 배터리를 아낀다).
 */
fun serviceNeedsWakeLock(deleting: Boolean, captchaShown: Boolean, guestbookSending: Boolean, commentWatching: Boolean): Boolean =
    deleting && !captchaShown || guestbookSending || commentWatching
