package com.v2ray.ang.ui.server

import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.v2ray.ang.R
import com.v2ray.ang.fmt.QyProxyFmt
import com.v2ray.ang.ui.base.BaseComponentActivity
import com.v2ray.ang.ui.compose.AppTopBar
import com.v2ray.ang.ui.server.ProfileEditorResult.finishSaved

class ServerQyProxyActivity : BaseComponentActivity() {
    private val viewModel: QyProxyEditorViewModel by viewModels {
        viewModelFactory { initializer { QyProxyEditorViewModel(createSavedStateHandle()) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel.open(intent.getStringExtra("guid").orEmpty(), intent.getStringExtra("subscriptionId").orEmpty(),
            intent.getBooleanExtra("isRunning", false))
    }

    @Composable
    override fun ScreenContent() {
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        val fragmentFocus = remember { FocusRequester() }
        val primaryFocus = remember { FocusRequester() }
        var focusedFragmentField by remember { mutableStateOf<QyProxyField?>(null) }
        var pendingFocus by remember { mutableStateOf<FocusRequester?>(null) }
        LaunchedEffect(state.role, state.fragmentEnabled, pendingFocus) {
            val target = pendingFocus
            if ((target === primaryFocus && state.role == QyProxyFmt.PRIMARY) ||
                (target === fragmentFocus && QyProxyFmt.supportsFragment(state.role) && !state.fragmentEnabled)) {
                target?.requestFocus()
                pendingFocus = null
            }
        }
        LaunchedEffect(state.savedGuid) {
            state.savedGuid?.let { finishSaved(it, state.restartService) }
        }
        Scaffold(topBar = {
            AppTopBar(title = stringResource(R.string.server_qyproxy), onBackClick = { finish() }, actions = {
                IconButton(onClick = { viewModel.onAction(QyProxyEditorAction.Save) }, enabled = state.ready && !state.saving) {
                    Icon(painterResource(R.drawable.ic_fab_check), contentDescription = stringResource(R.string.acc_save))
                }
            })
        }) { innerPadding ->
            Column(modifier = Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding)
                .imePadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (state.loading || state.saving) CircularProgressIndicator()
                state.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                Text(stringResource(R.string.qyproxy_credentials_hint))
                Column(Modifier.selectableGroup()) {
                    listOf(QyProxyFmt.PRIMARY to R.string.qyproxy_primary, QyProxyFmt.CN2 to R.string.qyproxy_cn2,
                        QyProxyFmt.CN2_DOWNLOAD to R.string.qyproxy_cn2_download).forEach { (role, label) ->
                        key(role) {
                            Row(modifier = Modifier.fillMaxWidth()
                                .then(if (role == QyProxyFmt.PRIMARY) Modifier.focusRequester(primaryFocus) else Modifier)
                                .selectable(selected = state.role == role, role = Role.RadioButton,
                                enabled = state.ready && !state.saving, onClick = {
                                    if (role == QyProxyFmt.PRIMARY && focusedFragmentField != null) pendingFocus = primaryFocus
                                    viewModel.onAction(QyProxyEditorAction.Role(role))
                                })
                                .padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RadioButton(selected = state.role == role, onClick = null, enabled = state.ready && !state.saving)
                                Text(stringResource(label))
                            }
                        }
                    }
                }
                QyProxyField.entries.forEach { field ->
                    if (field == QyProxyField.FragmentPackets && QyProxyFmt.supportsFragment(state.role)) {
                        key(field, "toggle") {
                            Row(modifier = Modifier.fillMaxWidth().focusRequester(fragmentFocus)
                                .toggleable(value = state.fragmentEnabled, role = Role.Switch,
                                    enabled = state.ready && !state.saving, onValueChange = { enabled ->
                                        if (!enabled && focusedFragmentField != null) pendingFocus = fragmentFocus
                                        viewModel.onAction(QyProxyEditorAction.Fragment(enabled))
                                    }).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Switch(checked = state.fragmentEnabled, onCheckedChange = null, enabled = state.ready && !state.saving)
                                Text(stringResource(R.string.qyproxy_fragment_enabled))
                            }
                            Text(stringResource(R.string.qyproxy_fragment_hint))
                        }
                    }
                    if (field.fragment && (!state.fragmentEnabled || !QyProxyFmt.supportsFragment(state.role))) return@forEach
                    key(field) {
                        OutlinedTextField(value = state.fields[field].orEmpty(), onValueChange = {
                            viewModel.onAction(QyProxyEditorAction.Edit(field, it))
                        }, label = { Text(stringResource(field.label)) }, modifier = Modifier.fillMaxWidth()
                            .onFocusChanged {
                                if (field.fragment) {
                                    if (it.isFocused) focusedFragmentField = field
                                    else if (focusedFragmentField == field) focusedFragmentField = null
                                }
                            },
                            enabled = state.ready && !state.saving, singleLine = true,
                            visualTransformation = if (field == QyProxyField.Password) PasswordVisualTransformation() else VisualTransformation.None,
                            keyboardOptions = KeyboardOptions(keyboardType = when {
                                field.numeric -> KeyboardType.Number
                                field == QyProxyField.Password -> KeyboardType.Password
                                else -> KeyboardType.Text
                            }))
                    }
                }
            }
        }
    }
}
