package app.androidrik.rikkahub.ui.pages.extensions.workspace

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import app.androidrik.rikkahub.ui.components.ui.AppButton as Button
import app.androidrik.rikkahub.ui.components.haze.GlassTopBarScaffold
import app.androidrik.rikkahub.ui.components.haze.pageGlassTopBarColors
import app.androidrik.rikkahub.ui.context.LocalSettings
import androidx.compose.material3.ButtonDefaults
import app.androidrik.rikkahub.ui.components.ui.AppFilledTonalButton as FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import app.androidrik.rikkahub.ui.components.ui.AppLoadingIndicator as LoadingIndicator
import androidx.compose.material3.MaterialTheme
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedButton as OutlinedButton
import app.androidrik.rikkahub.ui.components.ui.AppOutlinedTextField as OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import app.androidrik.rikkahub.ui.components.ui.AppSwitch as Switch
import androidx.compose.material3.Text
import app.androidrik.rikkahub.ui.components.ui.AppTextButton as TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.CloudServer
import me.rerere.hugeicons.stroke.Connect
import me.rerere.hugeicons.stroke.FileImport
import me.rerere.hugeicons.stroke.FingerPrint
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.hugeicons.stroke.Key01
import me.rerere.hugeicons.stroke.Tick02
import me.rerere.hugeicons.stroke.View
import me.rerere.hugeicons.stroke.ViewOff
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.TriangleAlert
import app.androidrik.rikkahub.R
import app.androidrik.rikkahub.ui.components.nav.BackButton
import app.androidrik.rikkahub.ui.components.ui.CardGroup
import app.androidrik.rikkahub.ui.components.ui.CardGroupIcon
import app.androidrik.rikkahub.ui.context.LocalNavController
import app.androidrik.rikkahub.ui.theme.CustomColors
import app.androidrik.workspace.ssh.SshAuthType
import app.androidrik.workspace.ssh.SshHostKey
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import java.io.ByteArrayOutputStream
import java.io.InputStream

private const val MAX_PRIVATE_KEY_BYTES = 64 * 1024

@Composable
fun WorkspaceSshEditorPage(id: String?) {
    val navController = LocalNavController.current
    val vm: WorkspaceSshEditorVM = koinViewModel(key = "ssh-editor-$id", parameters = { parametersOf(id) })
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // 测试连接和保存针对开始时的表单快照, 期间锁定表单
    val editable = !state.busy

    LaunchedEffect(state.saved) {
        if (state.saved) navController.popBackStack()
    }

    val privateKeyPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readLimited(MAX_PRIVATE_KEY_BYTES) }
        }.getOrNull()
        if (text != null) vm.update { it.copy(privateKey = text.trim()) }
    }

    val jumpPrivateKeyPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readLimited(MAX_PRIVATE_KEY_BYTES) }
        }.getOrNull()
        if (text != null) vm.update { it.copy(jumpPrivateKey = text.trim()) }
    }

    GlassTopBarScaffold(displaySetting = LocalSettings.current.displaySetting,
        topBar = {
            TopAppBar(
                title = { Text(if (vm.isNew) stringResource(R.string.workspace_ssh_editor_title_new) else stringResource(R.string.workspace_ssh_editor_title_edit)) },
                navigationIcon = { BackButton() },
                actions = {
                    IconButton(onClick = vm::save, enabled = !state.busy) {
                        Icon(HugeIcons.Tick02, contentDescription = stringResource(R.string.workspace_ssh_editor_save))
                    }
                },
                colors = pageGlassTopBarColors(CustomColors.topBarColors),
            )
        },
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(
                    PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = innerPadding.calculateTopPadding() + 8.dp,
                        bottom = innerPadding.calculateBottomPadding() + 16.dp,
                    )
                ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (state.verificationPending) {
                Text(stringResource(R.string.workspace_ssh_editor_verification_pending))
            }
            if (state.credentialsInvalid) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Lucide.TriangleAlert,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.workspace_ssh_editor_credentials_cleared_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Text(
                                text = stringResource(R.string.workspace_ssh_editor_credentials_cleared_notice),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                }
            }

            Column {
                CardGroup(title = { Text(stringResource(R.string.workspace_ssh_editor_basic)) }) {
                    formItem(headlineContent = { Text(stringResource(R.string.workspace_ssh_editor_name)) }) {
                        OutlinedTextField(
                            enabled = editable,
                            value = state.name,
                            onValueChange = { value -> vm.update { it.copy(name = value) } },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text(stringResource(R.string.workspace_ssh_editor_name_placeholder)) },
                            singleLine = true,
                        )
                    }
                }
            }

            Column {
                CardGroup(title = { Text(stringResource(R.string.workspace_ssh_editor_connection)) }) {
                    formItem(headlineContent = { Text(stringResource(R.string.workspace_ssh_editor_host)) }) {
                        OutlinedTextField(
                            enabled = editable,
                            value = state.host,
                            onValueChange = { value -> vm.update { it.copy(host = value.trim()) } },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text(stringResource(R.string.workspace_ssh_editor_host_placeholder)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        )
                    }
                    formItem(headlineContent = { Text(stringResource(R.string.workspace_ssh_editor_port)) }) {
                        OutlinedTextField(
                            enabled = editable,
                            value = state.port,
                            onValueChange = { value ->
                                vm.update { it.copy(port = value.filter(Char::isDigit).take(5)) }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                    }
                    formItem(headlineContent = { Text(stringResource(R.string.workspace_ssh_editor_username)) }) {
                        OutlinedTextField(
                            enabled = editable,
                            value = state.username,
                            onValueChange = { value -> vm.update { it.copy(username = value.trim()) } },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                    }
                }
            }

            Column {
                CardGroup(title = { Text(stringResource(R.string.workspace_ssh_editor_jump)) }) {
                    item(
                        leadingContent = { CardGroupIcon(HugeIcons.CloudServer) },
                        headlineContent = { Text(stringResource(R.string.workspace_ssh_editor_jump)) },
                        supportingContent = { Text(stringResource(R.string.workspace_ssh_editor_jump_desc)) },
                        trailingContent = {
                            Switch(
                                checked = state.jumpEnabled,
                                onCheckedChange = { checked -> vm.update { it.copy(jumpEnabled = checked) } },
                                enabled = editable,
                            )
                        },
                    )
                    if (state.jumpEnabled) {
                        formItem(headlineContent = { Text(stringResource(R.string.workspace_ssh_editor_host)) }) {
                            OutlinedTextField(
                                enabled = editable,
                                value = state.jumpHost,
                                onValueChange = { value -> vm.update { it.copy(jumpHost = value.trim()) } },
                                modifier = Modifier.fillMaxWidth(),
                                placeholder = { Text(stringResource(R.string.workspace_ssh_editor_host_placeholder)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            )
                        }
                        formItem(headlineContent = { Text(stringResource(R.string.workspace_ssh_editor_port)) }) {
                            OutlinedTextField(
                                enabled = editable,
                                value = state.jumpPort,
                                onValueChange = { value ->
                                    vm.update { it.copy(jumpPort = value.filter(Char::isDigit).take(5)) }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            )
                        }
                        formItem(headlineContent = { Text(stringResource(R.string.workspace_ssh_editor_username)) }) {
                            OutlinedTextField(
                                enabled = editable,
                                value = state.jumpUsername,
                                onValueChange = { value -> vm.update { it.copy(jumpUsername = value.trim()) } },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                            )
                        }
                        formItem(headlineContent = { Text(stringResource(R.string.workspace_ssh_editor_jump_auth)) }) {
                            val options = listOf(
                                SshAuthType.PASSWORD to stringResource(R.string.workspace_ssh_editor_password),
                                SshAuthType.PRIVATE_KEY to stringResource(R.string.workspace_ssh_editor_private_key),
                            )
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                options.forEachIndexed { index, (type, label) ->
                                    SegmentedButton(
                                        enabled = editable,
                                        selected = state.jumpAuthType == type,
                                        onClick = { vm.update { it.copy(jumpAuthType = type) } },
                                        shape = SegmentedButtonDefaults.itemShape(index, options.size),
                                    ) {
                                        Text(label)
                                    }
                                }
                            }
                        }
                        when (state.jumpAuthType) {
                            SshAuthType.PASSWORD -> formItem(headlineContent = { Text(stringResource(R.string.workspace_ssh_editor_password)) }) {
                                SecretTextField(
                                    enabled = editable,
                                    value = state.jumpPassword,
                                    onValueChange = { value -> vm.update { it.copy(jumpPassword = value) } },
                                    placeholder = if (state.hasSavedJumpPassword) stringResource(R.string.workspace_ssh_editor_saved_keep) else null,
                                )
                            }

                            SshAuthType.PRIVATE_KEY -> {
                                formItem(headlineContent = { Text(stringResource(R.string.workspace_ssh_editor_private_key)) }) {
                                    OutlinedTextField(
                                        enabled = editable,
                                        value = state.jumpPrivateKey,
                                        onValueChange = { value -> vm.update { it.copy(jumpPrivateKey = value) } },
                                        modifier = Modifier.fillMaxWidth(),
                                        placeholder = {
                                            Text(
                                                if (state.hasSavedJumpPrivateKey) {
                                                    stringResource(R.string.workspace_ssh_editor_saved_keep)
                                                } else {
                                                    "-----BEGIN OPENSSH PRIVATE KEY-----"
                                                }
                                            )
                                        },
                                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        minLines = 3,
                                        maxLines = 8,
                                    )
                                    OutlinedButton(
                                        enabled = editable,
                                        onClick = { jumpPrivateKeyPicker.launch(arrayOf("*/*")) },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Icon(
                                            HugeIcons.FileImport,
                                            contentDescription = null,
                                            modifier = Modifier.size(ButtonDefaults.IconSize),
                                        )
                                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                                        Text(stringResource(R.string.workspace_ssh_editor_import_key))
                                    }
                                }
                                formItem(headlineContent = { Text(stringResource(R.string.workspace_ssh_editor_passphrase)) }) {
                                    SecretTextField(
                                        enabled = editable,
                                        value = state.jumpPassphrase,
                                        onValueChange = { value -> vm.update { it.copy(jumpPassphrase = value) } },
                                        placeholder = stringResource(R.string.workspace_ssh_editor_passphrase_placeholder),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Column {
                CardGroup(title = { Text(stringResource(R.string.workspace_ssh_editor_auth)) }) {
                    formItem(headlineContent = { Text(stringResource(R.string.workspace_ssh_editor_auth_method)) }) {
                        val options = listOf(
                            SshAuthType.PASSWORD to stringResource(R.string.workspace_ssh_editor_password),
                            SshAuthType.PRIVATE_KEY to stringResource(R.string.workspace_ssh_editor_private_key),
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            options.forEachIndexed { index, (type, label) ->
                                SegmentedButton(
                                    enabled = editable,
                                    selected = state.authType == type,
                                    onClick = { vm.update { it.copy(authType = type) } },
                                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                                ) {
                                    Text(label)
                                }
                            }
                        }
                    }
                    when (state.authType) {
                        SshAuthType.PASSWORD -> formItem(headlineContent = { Text(stringResource(R.string.workspace_ssh_editor_password)) }) {
                            SecretTextField(
                                enabled = editable,
                                value = state.password,
                                onValueChange = { value -> vm.update { it.copy(password = value) } },
                                placeholder = if (state.hasSavedPassword) stringResource(R.string.workspace_ssh_editor_saved_keep) else null,
                            )
                        }

                        SshAuthType.PRIVATE_KEY -> {
                            formItem(
                                headlineContent = { Text(stringResource(R.string.workspace_ssh_editor_private_key)) },
                                supportingContent = { Text(stringResource(R.string.workspace_ssh_editor_private_key_desc)) },
                            ) {
                                OutlinedTextField(
                                    enabled = editable,
                                    value = state.privateKey,
                                    onValueChange = { value -> vm.update { it.copy(privateKey = value) } },
                                    modifier = Modifier.fillMaxWidth(),
                                    placeholder = {
                                        Text(
                                            if (state.hasSavedPrivateKey) {
                                                stringResource(R.string.workspace_ssh_editor_saved_keep)
                                            } else {
                                                "-----BEGIN OPENSSH PRIVATE KEY-----"
                                            }
                                        )
                                    },
                                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    minLines = 3,
                                    maxLines = 8,
                                )
                                OutlinedButton(
                                    enabled = editable,
                                    onClick = { privateKeyPicker.launch(arrayOf("*/*")) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(
                                        HugeIcons.FileImport,
                                        contentDescription = null,
                                        modifier = Modifier.size(ButtonDefaults.IconSize),
                                    )
                                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                                    Text(stringResource(R.string.workspace_ssh_editor_import_key))
                                }
                            }
                            formItem(headlineContent = { Text(stringResource(R.string.workspace_ssh_editor_passphrase)) }) {
                                SecretTextField(
                                    enabled = editable,
                                    value = state.passphrase,
                                    onValueChange = { value -> vm.update { it.copy(passphrase = value) } },
                                    placeholder = stringResource(R.string.workspace_ssh_editor_passphrase_placeholder),
                                )
                            }
                        }
                    }
                }
            }

            Column {
                CardGroup(title = { Text(stringResource(R.string.workspace_ssh_editor_working_dir)) }) {
                    formItem(
                        headlineContent = { Text(stringResource(R.string.workspace_ssh_editor_remote_dir)) },
                        supportingContent = { Text(stringResource(R.string.workspace_ssh_editor_remote_dir_desc)) },
                    ) {
                        OutlinedTextField(
                            enabled = editable,
                            value = state.remoteDir,
                            onValueChange = { value -> vm.update { it.copy(remoteDir = value.trim()) } },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("/home/user/project") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        )
                    }
                }
            }

            Column {
                CardGroup(title = { Text(stringResource(R.string.workspace_ssh_editor_security)) }) {
                    item(
                        leadingContent = { CardGroupIcon(HugeIcons.FingerPrint) },
                        headlineContent = { Text(stringResource(R.string.workspace_ssh_editor_host_key)) },
                        supportingContent = {
                            val hostKey = state.hostKey
                            if (hostKey == null) {
                                Text(stringResource(R.string.workspace_ssh_editor_host_key_unconfirmed))
                            } else {
                                Text(
                                    text = "${hostKey.type}\n${hostKey.fingerprint}",
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                        },
                    )
                    if (state.jumpEnabled) {
                        item(
                            leadingContent = { CardGroupIcon(HugeIcons.FingerPrint) },
                            headlineContent = { Text(stringResource(R.string.workspace_ssh_editor_jump_host_key)) },
                            supportingContent = {
                                val hostKey = state.jumpHostKey
                                if (hostKey == null) {
                                    Text(stringResource(R.string.workspace_ssh_editor_host_key_unconfirmed))
                                } else {
                                    Text(
                                        text = "${hostKey.type}\n${hostKey.fingerprint}",
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                            },
                        )
                    }
                }
            }

            Column {
                ProbeSection(
                    state = state,
                    onTest = vm::testConnection,
                )
            }
        }
    }

    state.pendingHostKey?.let { pending ->
        HostKeyDialog(
            actual = pending.actual,
            expected = pending.expected,
            address = "${pending.draft.host}:${pending.draft.port}",
            changedTitle = stringResource(R.string.workspace_ssh_editor_host_key_changed),
            onTrust = vm::trustHostKey,
            onDismiss = vm::dismissHostKey,
        )
    }

    state.pendingJumpHostKey?.let { pending ->
        HostKeyDialog(
            actual = pending.actual,
            expected = pending.expected,
            address = "${pending.draft.jump?.host}:${pending.draft.jump?.port}",
            changedTitle = stringResource(R.string.workspace_ssh_editor_jump_host_key_changed_title),
            onTrust = vm::trustJumpHostKey,
            onDismiss = vm::dismissJumpHostKey,
        )
    }

    state.error?.let { error ->
        val message = when (error) {
            is SshEditorError.Resource -> stringResource(error.id)
            is SshEditorError.Message -> error.text
        }
        AlertDialog(
            onDismissRequest = vm::dismissError,
            title = { Text(
                    if (state.canSaveAnyway) {
                        stringResource(R.string.workspace_ssh_editor_connect_failed)
                    } else {
                        stringResource(R.string.workspace_ssh_editor_error)
                    }
                ) },
            text = {
                Text(
                    if (state.canSaveAnyway) stringResource(R.string.workspace_ssh_editor_save_anyway_message, message) else message
                )
            },
            confirmButton = {
                if (state.canSaveAnyway) {
                    TextButton(onClick = vm::saveAnyway) { Text(stringResource(R.string.workspace_ssh_editor_save_anyway)) }
                } else {
                    TextButton(onClick = vm::dismissError) { Text(stringResource(R.string.confirm)) }
                }
            },
            dismissButton = if (state.canSaveAnyway) {
                { TextButton(onClick = vm::dismissError) { Text(stringResource(R.string.cancel)) } }
            } else {
                null
            },
        )
    }
}

@Composable
internal fun SecretTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String?,
    enabled: Boolean,
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        placeholder = placeholder?.let { { Text(it) } },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(if (visible) HugeIcons.ViewOff else HugeIcons.View, contentDescription = null)
            }
        },
    )
}

@Composable
private fun ProbeSection(
    state: WorkspaceSshEditorState,
    onTest: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FilledTonalButton(
            onClick = onTest,
            enabled = !state.busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (state.testing) {
                LoadingIndicator(modifier = Modifier.size(ButtonDefaults.IconSize))
            } else {
                Icon(HugeIcons.Connect, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
            }
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(
                if (state.testing) {
                    stringResource(R.string.workspace_ssh_editor_connecting)
                } else {
                    stringResource(R.string.workspace_ssh_editor_test)
                }
            )
        }
        state.probeResult?.let { result ->
            CardGroup(title = { Text(stringResource(R.string.workspace_ssh_editor_connected)) }) {
                item(
                    leadingContent = { CardGroupIcon(HugeIcons.CloudServer) },
                    headlineContent = { Text(stringResource(R.string.workspace_ssh_editor_shell)) },
                    supportingContent = { Text(result.shell) },
                )
                item(
                    leadingContent = { CardGroupIcon(HugeIcons.Folder01) },
                    headlineContent = { Text(stringResource(R.string.workspace_ssh_editor_working_dir)) },
                    supportingContent = {
                        Text(
                            when {
                                state.remoteDir.isBlank() || state.remoteDir == result.homeDir ->
                                    stringResource(R.string.workspace_ssh_editor_home_dir, result.homeDir)
                                result.remoteDirExists -> state.remoteDir
                                else -> stringResource(R.string.workspace_ssh_editor_dir_missing, state.remoteDir)
                            }
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun HostKeyDialog(
    actual: SshHostKey,
    expected: SshHostKey?,
    address: String,
    changedTitle: String,
    onTrust: () -> Unit,
    onDismiss: () -> Unit,
) {
    val changed = expected != null
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(HugeIcons.Key01, contentDescription = null) },
        title = { Text(
                if (changed) {
                    changedTitle
                } else {
                    stringResource(R.string.workspace_ssh_editor_host_key_confirm)
                }
            ) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (changed) {
                        stringResource(R.string.workspace_ssh_editor_host_key_changed_message, address)
                    } else {
                        val keyFile = actual.type.removePrefix("ssh-").substringBefore('-')
                        stringResource(
                            R.string.workspace_ssh_editor_host_key_first_message,
                            address,
                            "ssh-keygen -lf /etc/ssh/ssh_host_${keyFile}_key.pub",
                        )
                    }
                )
                Text(
                    text = "${actual.type}\n${actual.fingerprint}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
        },
        confirmButton = {
            if (changed) {
                Button(
                    onClick = onTrust,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text(stringResource(R.string.workspace_ssh_editor_trust_new_key)) }
            } else {
                TextButton(onClick = onTrust) { Text(stringResource(R.string.workspace_ssh_editor_trust_continue)) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

// 私钥文件很小, 超过上限的多半是选错了文件, 不整个读进内存
private fun InputStream.readLimited(limit: Int): String? {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        if (output.size() + read > limit) return null
        output.write(buffer, 0, read)
    }
    return output.toString(Charsets.UTF_8.name())
}
