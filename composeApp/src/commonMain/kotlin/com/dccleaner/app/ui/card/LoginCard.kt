package com.dccleaner.app.ui.card

import com.dccleaner.app.model.*

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.dccleaner.app.ui.dialog.keepWords
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.platform.LocalDensity
import com.dccleaner.app.ui.shared.PinnedBottomBar
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.TextField
import androidx.compose.runtime.key
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import com.dccleaner.app.ui.cleaner.BusyPrimaryButton
import com.dccleaner.app.ui.cleaner.filledFieldColors
import com.dccleaner.app.ui.theme.AppCard
import com.dccleaner.app.ui.theme.IconChip
import com.dccleaner.app.ui.theme.PickMark
import com.dccleaner.app.ui.theme.SectionTitle
import com.dccleaner.app.ui.theme.BusyIndicator

@Composable
fun LoginCard(
    uiColors: UiColors,
    savedAccounts: List<SavedAccount>,
    id: String,
    onIdChange: (String) -> Unit,
    pw: String,
    onPwChange: (String) -> Unit,
    saveLogin: Boolean,
    credentialStorageSupported: Boolean = true,
    onSaveLoginChange: (Boolean) -> Unit,
    isLoggingIn: Boolean,
    sessionExpired: Boolean,
    onSavedAccountClick: (SavedAccount) -> Unit,
    onDeleteSavedAccountClick: (SavedAccount) -> Unit,
    onLoginClick: () -> Unit,
    accountImage: @Composable (userId: String) -> ImageBitmap? = { null }
) {
    // 이 칸들은 카드 없이 화면 바탕 위에 놓인다. 라이트에서 칸 바탕(surfaceVariant)이 화면 바탕과 같은 색이라 칸이 안 보여 카드 색으로 채운다.
    val fieldColors = filledFieldColors(uiColors, uiColors.card)
    val passwordFocusRequester = remember { FocusRequester() }
    val loginEnabled = !isLoggingIn && id.isNotBlank() && pw.isNotBlank()
    var showLoginForm by rememberSaveable { mutableStateOf(false) }
    var passwordVisible by remember { mutableStateOf(false) }
    // 저장된 계정을 눌러 바로 로그인하는 중인 계정. 로그인이 끝났는데 이 화면이 남아 있으면 실패한 것이라
    // 채운 칸을 펼쳐 고쳐 쓰게 한다(성공하면 이 화면이 사라진다).
    var tappedAccount by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(isLoggingIn) {
        if (!isLoggingIn && tappedAccount != null) {
            tappedAccount = null
            showLoginForm = true
        }
    }

    val formOpen = showLoginForm || savedAccounts.isEmpty() || sessionExpired

    Column(Modifier.fillMaxWidth()) {
        if (sessionExpired) {
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(uiColors.warning.copy(alpha = 0.14f)).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = uiColors.warningText, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("로그인이 만료됐어요. 다시 로그인해 주세요.".keepWords(), style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium, color = uiColors.warningText)
            }
            Spacer(Modifier.height(24.dp))
        }

        // 저장된 계정 목록. "다른 계정으로 로그인"도 고를 수 있는 계정 하나처럼 같은 카드 마지막 줄에 둔다.
        // 칸을 펼쳐도 저장된 계정을 한 번에 누를 수 있게 목록을 접지 않는다.
        if (savedAccounts.isNotEmpty()) {
            SectionTitle("저장된 계정")
            Spacer(Modifier.height(8.dp))
            AppCard(uiColors, padding = 0.dp) {
                Spacer(Modifier.height(8.dp))
                savedAccounts.forEach { account -> key(account.id) {
                    val isSelected = showLoginForm && id == account.id && pw == account.password
                    val loggingInHere = isLoggingIn && tappedAccount == account.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                            .clip(MaterialTheme.shapes.small)
                            // 누르면 칸을 채우고 바로 로그인한다. 비밀번호가 저장돼 있지 않으면 칸만 채워 펼친다.
                            .clickable(enabled = !isLoggingIn, onClickLabel = "이 계정으로 로그인") {
                                onSavedAccountClick(account)
                                if (account.password.isBlank()) {
                                    showLoginForm = true
                                } else {
                                    tappedAccount = account.id
                                    onLoginClick()
                                }
                            }
                            .semantics { selected = isSelected }
                            .background(if (isSelected) uiColors.primary.copy(alpha = 0.08f) else Color.Transparent)
                            .heightIn(min = 60.dp)
                            .padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val image = accountImage(account.id)
                        if (image != null) ProfileImage(uiColors, image, 36.dp)
                        else IconChip(Icons.Default.Person, if (isSelected || loggingInHere) uiColors.primary else Color.Unspecified, size = 36.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(account.id, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                            if (loggingInHere || account.nickname.isNotEmpty()) {
                                Text(
                                    if (loggingInHere) "로그인 중…" else account.nickname,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (loggingInHere) uiColors.primary else uiColors.textSecondary
                                )
                            }
                        }
                        if (loggingInHere) BusyIndicator(
                            modifier = Modifier.padding(14.dp).size(20.dp),
                            color = uiColors.primary,
                            strokeWidth = 2.dp
                        ) else IconButton(onClick = { onDeleteSavedAccountClick(account) }) {
                            // 누르면 확인 창이 먼저 뜬다. 줄마다 빨간 휴지통이 서면 계정보다 먼저 보여 회색으로 둔다.
                            Icon(Icons.Default.Delete, contentDescription = "목록에서 제거", tint = uiColors.textSecondary, modifier = Modifier.size(20.dp))
                        }
                    }
                } }
                if (!formOpen) Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp).clip(MaterialTheme.shapes.small)
                        .clickable(role = Role.Button) { showLoginForm = true }
                        .heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconChip(Icons.Default.Add, uiColors.primary, size = 36.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("다른 계정으로 로그인", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = uiColors.primary)
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        if (savedAccounts.isNotEmpty()) {
            // 입력 칸을 접는 버튼이라 목록이 아니라 칸 바로 위에 둔다.
            if (formOpen && !sessionExpired) Row(
                Modifier.padding(vertical = 4.dp).clip(MaterialTheme.shapes.small).clickable(role = Role.Button) { showLoginForm = false }
                    .heightIn(min = 48.dp).padding(start = 4.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.KeyboardArrowUp, contentDescription = null, tint = uiColors.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(4.dp))
                Text("계정 선택으로 돌아가기", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = uiColors.primary)
            } else if (formOpen) Spacer(Modifier.height(16.dp))
        }

        if (formOpen) {
            // 비밀번호를 넣기 전에 불안을 줄인다. 초고속 삭제는 따로 동의를 받는다.
            Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = uiColors.textSecondary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("아이디·비밀번호는 디시인사이드로만 보내요".keepWords(), style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
            }
            Spacer(Modifier.height(12.dp))
            TextField(
                value = id,
                onValueChange = onIdChange,
                // 로그인 뒤 이 값으로 계정을 저장하고 초고속 삭제를 시작하므로, 로그인에 쓴 값과 달라지지 않게 잠근다.
                readOnly = isLoggingIn,
                label = { Text("아이디") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(
                    onNext = { passwordFocusRequester.requestFocus() }
                ),
                shape = MaterialTheme.shapes.medium,
                colors = fieldColors
            )
            Spacer(Modifier.height(8.dp))
            TextField(
                value = pw,
                onValueChange = onPwChange,
                readOnly = isLoggingIn,
                label = { Text("비밀번호") },
                trailingIcon = {
                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        Icon(
                            imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (passwordVisible) "비밀번호 숨기기" else "비밀번호 보기",
                            tint = uiColors.textSecondary
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(passwordFocusRequester),
                singleLine = true,
                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = { if (loginEnabled) onLoginClick() }
                ),
                shape = MaterialTheme.shapes.medium,
                colors = fieldColors
            )

            if (credentialStorageSupported) Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(vertical = 4.dp).clip(MaterialTheme.shapes.small)
                    .toggleable(value = saveLogin, role = Role.Checkbox, onValueChange = onSaveLoginChange)
                    .heightIn(min = 48.dp).padding(start = 4.dp, end = 12.dp)
            ) {
                PickMark(uiColors, saveLogin, multiple = true)
                Spacer(Modifier.width(8.dp))
                Text("로그인 정보 저장", style = MaterialTheme.typography.bodyMedium)
            } else Spacer(Modifier.height(16.dp))

            // 키보드가 떠 있는 동안만 버튼을 키보드 바로 위에 고정한다(저장된 계정이 있으면 칸 아래 버튼이 키보드에 가려졌다).
            // 키보드가 없을 때는 칸 바로 아래에 둔다(고정하면 "로그인 없이 쓰기" 묶음 너머로 버튼이 멀어진다).
            val loginButton: @Composable () -> Unit = {
                BusyPrimaryButton(
                    if (isLoggingIn) (if (sessionExpired) "재로그인 중..." else "로그인 중...") else if (sessionExpired) "재로그인" else "로그인",
                    busy = isLoggingIn, enabled = loginEnabled, onClick = onLoginClick
                )
            }
            if (WindowInsets.ime.getBottom(LocalDensity.current) > 0) PinnedBottomBar(loginButton) else loginButton()
        }
    }
}
