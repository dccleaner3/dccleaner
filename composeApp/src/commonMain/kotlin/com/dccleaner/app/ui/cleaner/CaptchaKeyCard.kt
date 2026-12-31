package com.dccleaner.app.ui.cleaner

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import com.dccleaner.app.model.*

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.screen.SheetHeader
import com.dccleaner.app.ui.screen.SheetTopSpacer
import com.dccleaner.app.ui.theme.BusyIndicator
import com.dccleaner.app.ui.theme.PrimaryButton
import com.dccleaner.app.ui.theme.SoftButton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TwoCaptchaSetupDialog(
    uiColors: UiColors,
    twocaptchaKey: String,
    onTwocaptchaKeyChange: (String) -> Unit,
    isTwocaptchaValid: Boolean?,
    onTwocaptchaValidChange: (Boolean?) -> Unit,
    isCheckingTwocaptcha: Boolean,
    onIsCheckingTwocaptchaChange: (Boolean) -> Unit,
    coroutine: CoroutineScope,
    snackbarHostState: SnackbarHostState,
    onValidateTwocaptchaKey: suspend (String) -> Boolean?,
    onOpenAutoCaptchaGuide: () -> Unit,
    onDismiss: () -> Unit
) {
    // 연결 문제 등으로 마지막 확인을 못 했다. 스낵바는 시트에 가려지므로 시트 안에서 알린다.
    var checkFailed by remember { mutableStateOf(false) }
    val check = {
        coroutine.launch {
            checkFailed = false
            onIsCheckingTwocaptchaChange(true)
            // 예전에 공백째 저장된 키도 고쳐 저장한다.
            val key = twocaptchaKey.trim()
            if (key != twocaptchaKey) onTwocaptchaKeyChange(key)
            val success = onValidateTwocaptchaKey(key)
            onTwocaptchaValidChange(success)
            checkFailed = success == null
            onIsCheckingTwocaptchaChange(false)

            // 확인하지 못했으면(null) 틀린 키로 표시하지 않고 시트 안에서만 알린다.
            when (success) {
                true -> snackbarHostState.showSnackbar("2Captcha가 연결됐어요")
                false -> snackbarHostState.showSnackbar("키가 맞지 않아요")
                null -> {}
            }
        }
        Unit
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetGesturesEnabled = false, dragHandle = SheetTopSpacer, containerColor = uiColors.background
    ) {
        TwoCaptchaSetupContent(
            uiColors, twocaptchaKey, isTwocaptchaValid, isCheckingTwocaptcha, checkFailed,
            onKeyChange = {
                // 붙여 넣을 때 딸려 온 앞뒤 공백·줄바꿈은 키가 아니다.
                onTwocaptchaKeyChange(it.trim())
                onTwocaptchaValidChange(null)
                checkFailed = false
            },
            onCheck = check, onOpenGuide = onOpenAutoCaptchaGuide, onDismiss = onDismiss
        )
    }
}

/** 2Captcha 설정 시트 안쪽. 키 하나만 받으므로 조건 시트처럼 내용만큼만 올라온다. */
@Composable
internal fun TwoCaptchaSetupContent(
    uiColors: UiColors,
    key: String,
    valid: Boolean?,
    checking: Boolean,
    checkFailed: Boolean,
    onKeyChange: (String) -> Unit,
    onCheck: () -> Unit,
    onOpenGuide: () -> Unit,
    onDismiss: () -> Unit,
    /** 키보드가 떠 있는지. */
    typing: Boolean = WindowInsets.ime.getBottom(LocalDensity.current) > 0
) {
    val failed = checkFailed && valid == null
    Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding()) {
        Box(Modifier.padding(horizontal = 20.dp)) { SheetHeader("2Captcha 설정", subtitle = null, onClose = onDismiss) }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 12.dp)) {
            // 지금 상태 한 줄. 결과가 바뀌면 화면 읽기도 다시 읽는다.
            val (text, icon, color) = when {
                checking -> Triple("API 키 확인 중…", null, Color.Unspecified)
                valid == true -> Triple("연결됨 · 캡챠를 자동으로 풀어요", Icons.Filled.CheckCircle, uiColors.success)
                valid == false -> Triple("키가 맞지 않아요. 다시 확인해 주세요", Icons.Rounded.ErrorOutline, uiColors.danger)
                failed -> Triple("연결이 안 돼 확인하지 못했어요", Icons.Rounded.ErrorOutline, uiColors.warningText)
                key.isNotBlank() -> Triple("API 키를 확인해 주세요", null, Color.Unspecified)
                else -> Triple("2Captcha 충전 후 API 키를 넣으면 캡챠를 자동으로 풀어요", null, Color.Unspecified)
            }
            val status: @Composable () -> Unit = {
                Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                    if (icon != null) {
                        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.padding(top = 2.dp).size(20.dp))
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(text.keepWords(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        color = if (valid == true) Color.Unspecified else color)
                }
            }
            // 오류는 칸 바로 아래에 둔다. 낮은 창에서 확인 버튼까지 내려도 같이 보인다.
            val error = !checking && (valid == false || failed)
            if (!error) {
                status()
                Spacer(Modifier.height(16.dp))
            }
            TextField(
                value = key,
                onValueChange = onKeyChange,
                label = { Text("2Captcha API 키") },
                placeholder = { Text("API 키를 붙여 넣어 주세요") },
                isError = valid == false && !checking,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                colors = filledFieldColors(uiColors, uiColors.card),
                singleLine = true,
                // 키는 영문·숫자다. 추천 단어·자동 고침이 끼지 않게 한다(글자는 그대로 보인다).
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                enabled = !checking
            )
            if (error) {
                Spacer(Modifier.height(8.dp))
                status()
            }
            // 키를 넣은 뒤엔 키 확인이 주 버튼이라 키 얻기는 칸 아래로 낮춘다. 키보드가 뜨면 확인 버튼이 가리지 않게 그 아래로 내린다.
            val getKey: @Composable () -> Unit = { if (key.isNotBlank()) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SoftButton("2Captcha 키 얻기", onOpenGuide, compact = true)
                if (valid == true && !checking) SoftButton("다시 확인", onCheck, compact = true)
            } }
            if (!typing) getKey()
            Spacer(Modifier.height(if (typing) 12.dp else 24.dp))
            when {
                key.isBlank() -> PrimaryButton("2Captcha 키 얻기", onOpenGuide, Modifier.fillMaxWidth())
                // 연결되면 할 일이 끝났으니 닫는다.
                valid == true && !checking -> PrimaryButton("완료", onDismiss, Modifier.fillMaxWidth())
                else -> BusyPrimaryButton(
                    when { checking -> "확인 중…"; valid == false || failed -> "다시 확인"; else -> "키 확인" }, busy = checking, onClick = onCheck
                )
            }
            if (typing) getKey()
        }
    }
}

/** 누른 뒤 기다리는 동안 도는 표시를 보이는 주 버튼. 기다리는 동안은 색을 그대로 두고 누르기만 막는다. */
@Composable
internal fun BusyPrimaryButton(text: String, busy: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    if (!busy) PrimaryButton(text, onClick, Modifier.fillMaxWidth(), enabled = enabled)
    else Button(
        onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(disabledContainerColor = MaterialTheme.colorScheme.primary, disabledContentColor = MaterialTheme.colorScheme.onPrimary)
    ) {
        BusyIndicator(Modifier.size(20.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}
