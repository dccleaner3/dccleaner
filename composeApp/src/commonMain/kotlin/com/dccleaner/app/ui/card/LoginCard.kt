package com.dccleaner.app.ui.card

import com.dccleaner.app.model.*

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextAlign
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
import com.dccleaner.app.ui.theme.dccleanerOutlinedTextFieldColors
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
    onLoginClick: () -> Unit
) {
    val primaryColor = uiColors.primary
    // 이 칸들은 카드 없이 화면 바탕 위에 놓인다. 라이트에서 칸 바탕(surfaceVariant)이 화면 바탕과 같은 색이라 칸이 안 보여 카드 색으로 채운다.
    val fieldColors = dccleanerOutlinedTextFieldColors(uiColors.copy(surfaceVariant = uiColors.card))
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

    Column(Modifier.fillMaxWidth()) {
        if (sessionExpired) {
            Text(
                "로그인이 만료됐어요. 다시 로그인해 주세요.",
                style = MaterialTheme.typography.bodyMedium,
                color = uiColors.danger
            )
            Spacer(Modifier.height(16.dp))
        }

        // 저장된 계정 목록
        if (savedAccounts.isNotEmpty()) {
            // 아래 "로그인 없이 쓰기"·클리너 탭 묶음 제목과 같은 모양(회색, 4dp 들임, 카드까지 8dp).
            Text(
                "저장된 계정",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = uiColors.textSecondary,
                modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)
            )
            Spacer(Modifier.height(8.dp))

            // 한 묶음 카드 안에 줄로 나눈다(더보기 탭 목록과 같은 모양).
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = uiColors.card),
                shape = RoundedCornerShape(16.dp)
            ) {
                savedAccounts.forEachIndexed { index, account ->
                    if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = uiColors.outline)
                    val isSelected = showLoginForm && id == account.id && pw == account.password
                    val loggingInHere = isLoggingIn && tappedAccount == account.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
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
                            .background(if (isSelected) uiColors.primary.copy(alpha = 0.1f) else Color.Transparent)
                            .padding(start = 16.dp, top = 12.dp, end = 4.dp, bottom = 12.dp),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                account.id,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            if (loggingInHere || account.nickname.isNotEmpty()) {
                                Text(
                                    if (loggingInHere) "로그인 중…" else account.nickname,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (loggingInHere) uiColors.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (loggingInHere) BusyIndicator(
                            modifier = Modifier.padding(12.dp).size(20.dp),
                            color = uiColors.primary,
                            strokeWidth = 2.dp
                        ) else IconButton(
                            onClick = {
                                onDeleteSavedAccountClick(account)
                            }
                        ) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "목록에서 제거",
                                tint = uiColors.danger,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }

        if (savedAccounts.isNotEmpty() && !sessionExpired) {
            TextButton(onClick = { showLoginForm = !showLoginForm }, modifier = Modifier.fillMaxWidth()) {
                Text(if (showLoginForm) "계정 선택으로 돌아가기" else "다른 계정으로 로그인")
            }
        }
        if (showLoginForm || savedAccounts.isEmpty() || sessionExpired) {
        OutlinedTextField(
            value = id,
            onValueChange = onIdChange,
            label = { Text("아이디") },
            leadingIcon = {
                Icon(Icons.Default.Person, contentDescription = null)
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(
                onNext = { passwordFocusRequester.requestFocus() }
            ),
            shape = RoundedCornerShape(12.dp),
            colors = fieldColors
        )

        Spacer(Modifier.height(8.dp))

        OutlinedTextField(
            value = pw,
            onValueChange = onPwChange,
            label = { Text("비밀번호") },
            leadingIcon = {
                Icon(Icons.Default.Lock, contentDescription = null)
            },
            trailingIcon = {
                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                    Icon(
                        imageVector = if (passwordVisible) {
                            Icons.Default.VisibilityOff
                        } else {
                            Icons.Default.Visibility
                        },
                        contentDescription = if (passwordVisible) "비밀번호 숨기기" else "비밀번호 보기"
                    )
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(passwordFocusRequester),
            singleLine = true,
            visualTransformation = if (passwordVisible) {
                VisualTransformation.None
            } else {
                PasswordVisualTransformation()
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(
                onDone = { if (loginEnabled) onLoginClick() }
            ),
            shape = RoundedCornerShape(12.dp),
            colors = fieldColors
        )

        Spacer(Modifier.height(16.dp))

        if (credentialStorageSupported) {
            // 로그인 정보 저장 체크박스
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().toggleable(value = saveLogin, role = Role.Checkbox, onValueChange = onSaveLoginChange)
            ) {
                Checkbox(
                    checked = saveLogin,
                    onCheckedChange = null,
                    colors = CheckboxDefaults.colors(checkedColor = primaryColor)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "로그인 정보 저장",
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            Spacer(Modifier.height(24.dp))
        } else {
            Spacer(Modifier.height(8.dp))
        }

        // 키보드가 떠 있는 동안만 버튼을 키보드 바로 위에 고정한다(저장된 계정이 있으면 칸 아래 버튼이 키보드에 가려졌다).
        // 키보드가 없을 때는 칸 바로 아래에 둔다(고정하면 "로그인 없이 쓰기" 묶음 너머로 버튼이 멀어진다).
        val loginButton: @Composable () -> Unit = {
            Button(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                onClick = onLoginClick,
                enabled = loginEnabled, // 로그인 중이거나 입력값이 없으면 비활성화
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = primaryColor)
            ) {
                if (isLoggingIn) {
                    BusyIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (sessionExpired) "재로그인 중..." else "로그인 중...",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                } else {
                    Text(
                        if (sessionExpired) "재로그인" else "로그인",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        if (WindowInsets.ime.getBottom(LocalDensity.current) > 0) PinnedBottomBar(loginButton) else loginButton()

        // 비밀번호를 넣는 순간의 불안을 줄인다. 초고속 삭제는 따로 동의를 받는다.
        Text(
            "아이디·비밀번호는 디시인사이드로만 보내요".keepWords(),
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        }
    }
}
