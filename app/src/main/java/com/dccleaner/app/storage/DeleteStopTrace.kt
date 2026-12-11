package com.dccleaner.app.storage

import android.content.Context
import com.dccleaner.app.runtime.StopTraceStore
import java.io.File

/** 앱이 꺼져 멈춘 일반 삭제의 표시. noBackupFilesDir라 기기 백업에서 빠진다(PRIVACY.md). 서비스(남기기·지우기)와 화면(읽기·닫기)이 같이 쓴다. */
fun deleteStopTraceStore(context: Context) =
    StopTraceStore(File(context.applicationContext.noBackupFilesDir, "delete_stop_trace"))

/** 앱이 꺼져 멈춘 방명록 보내기의 표시(같은 [StopTraceStore], 계정·시작 시각만). 보내기를 시작하면 남기고 끝까지 갔거나 그만두면 지운다. */
fun guestbookStopTraceStore(context: Context) =
    StopTraceStore(File(context.applicationContext.noBackupFilesDir, "guestbook_stop_trace"))

/** 댓글 자동 정리가 돌고 있었다는 표시. 켜면 남기고 사용자가 끄거나 로그아웃하면 지운다. 앱이 꺼져 멈추면 남아 다시 살아날 때 한 번 알린다. */
fun commentCleanerStopTraceStore(context: Context) =
    StopTraceStore(File(context.applicationContext.noBackupFilesDir, "comment_cleaner_stop_trace"))
