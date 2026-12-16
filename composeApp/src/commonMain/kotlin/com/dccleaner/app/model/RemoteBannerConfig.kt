package com.dccleaner.app.model

data class RemoteBannerConfig(
    val id: String,
    val type: String,
    val text: String,
    val actionText: String?,
    val actionUrl: String?,
    val backgroundColor: String?,
    val textColor: String?,
    val dismissible: Boolean,
    /** 이 버전까지만 보인다(예: 새 버전 알림). 없으면 모든 버전. 이 칸을 모르는 3.0.0 이하는 늘 보인다. */
    val maxVersion: String? = null
)
