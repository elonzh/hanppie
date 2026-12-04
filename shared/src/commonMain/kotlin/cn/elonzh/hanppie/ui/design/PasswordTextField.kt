package cn.elonzh.hanppie.ui.design

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.password
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import top.yukonga.miuix.kmp.basic.TextField

private val PasswordMaskTransformation = OutputTransformation {
    if (length > 0) replace(0, length, "\u2022".repeat(length))
}

@Composable
internal fun PasswordTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    masked: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val state = remember { TextFieldState(value) }
    val currentValue by rememberUpdatedState(value)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    LaunchedEffect(value) {
        if (state.text.toString() != value) state.setTextAndPlaceCursorAtEnd(value)
    }
    TextField(
        state = state,
        modifier = if (masked) modifier.semantics { password() } else modifier,
        label = label,
        enabled = enabled,
        inputTransformation = InputTransformation {
            val next = asCharSequence().toString()
            if (next != currentValue) currentOnValueChange(next)
        },
        keyboardOptions = keyboardOptions,
        lineLimits = TextFieldLineLimits.SingleLine,
        outputTransformation = if (masked) PasswordMaskTransformation else null,
        trailingIcon = trailingIcon,
    )
}
