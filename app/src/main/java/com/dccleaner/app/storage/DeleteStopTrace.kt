package com.dccleaner.app.storage

import android.content.Context
import com.dccleaner.app.runtime.StopTraceStore
import java.io.File

/** 앱이 꺼져 멈춘 일반 삭제의 표시. noBackupFilesDir라 기기 백업에서 빠진다(PRIVACY.md). 서비스(남기기·지우기)와 화면(읽기·닫기)이 같이 쓴다. */
fun deleteStopTraceStore(context: Context) =
    StopTraceStore(File(context.applicationContext.noBackupFilesDir, "delete_stop_trace"))
