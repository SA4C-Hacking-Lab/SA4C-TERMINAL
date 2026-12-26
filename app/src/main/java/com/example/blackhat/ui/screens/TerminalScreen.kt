package com.example.blackhat.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.blackhat.model.AppCopy
import com.example.blackhat.model.AppLanguage
import com.example.blackhat.model.TerminalLine
import com.example.blackhat.model.TerminalLineType
import com.example.blackhat.ui.theme.CrimsonAlert
import com.example.blackhat.ui.theme.CyberCyan
import com.example.blackhat.ui.theme.JetBrainsMonoFontFamily
import com.example.blackhat.ui.theme.MatrixEmerald
import com.example.blackhat.ui.theme.TacticalAmber
import com.example.blackhat.ui.theme.TerminalBg
import com.example.blackhat.ui.theme.TerminalBorder

@Composable
fun TerminalScreen(
    language: AppLanguage,
    promptPath: String,
    lines: List<TerminalLine>,
    commandHistory: List<String>,
    isBusy: Boolean,
    onSubmitCommand: (String) -> Unit,
    onCancelTask: () -> Unit,
    onAutocomplete: (String) -> String,
    onClear: () -> Unit,
    fullLogText: () -> String,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val copy = AppCopy.forLang(language)
    var inputText by remember { mutableStateOf("") }
    var historyCursor by remember { mutableIntStateOf(-1) }
    val listState = rememberLazyListState()

    val quickCommands = listOf(
        "neofetch",
        "pkg list",
        "deeprecon github.com",
        "wayback example.org",
        "bgp 1.1.1.1",
        "dnssec cloudflare.com",
        "techstack https://github.com",
        "ls",
        "help",
    )

    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) {
            listState.animateScrollToItem(lines.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Terminal Header Bar
        Surface(
            color = TerminalBg,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, TerminalBorder),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Terminal,
                        contentDescription = null,
                        tint = MatrixEmerald,
                        modifier = Modifier.size(20.dp),
                    )
                    Column {
                        Text(
                            text = copy.terminalTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = Color(0xFFEAF2FA),
                        )
                        Text(
                            text = copy.terminalSubtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF8EA3B8),
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isBusy) {
                        IconButton(
                            onClick = onCancelTask,
                            modifier = Modifier.testTag("terminal_ctrl_c_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.StopCircle,
                                contentDescription = "Cancel (Ctrl+C)",
                                tint = CrimsonAlert,
                            )
                        }
                    }
                    IconButton(
                        onClick = { onSubmitCommand("help") },
                        modifier = Modifier.testTag("terminal_help_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.HelpOutline,
                            contentDescription = copy.terminalHelp,
                            tint = CyberCyan,
                        )
                    }
                    IconButton(
                        onClick = {
                            copyToClipboard(context, "BlackHatL Terminal Log", fullLogText(), copy.copiedToast)
                        },
                        modifier = Modifier.testTag("terminal_copy_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = copy.copyReport,
                            tint = Color(0xFF94A7BC),
                        )
                    }
                    IconButton(
                        onClick = onClear,
                        modifier = Modifier.testTag("terminal_clear_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = copy.terminalClear,
                            tint = CrimsonAlert,
                        )
                    }
                }
            }
        }

        // Quick-Command Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            quickCommands.forEach { cmd ->
                AssistChip(
                    onClick = {
                        if (cmd in listOf("help", "neofetch", "pkg list", "ls")) {
                            onSubmitCommand(cmd)
                        } else {
                            inputText = cmd
                        }
                    },
                    label = {
                        Text(
                            text = cmd,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        )
                    },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = TerminalBg,
                        labelColor = CyberCyan,
                    ),
                    border = BorderStroke(1.dp, TerminalBorder),
                )
            }
        }

        // Terminal Output Buffer
        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            color = TerminalBg,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, TerminalBorder),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                if (isBusy) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = MatrixEmerald,
                        trackColor = TerminalBorder,
                    )
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("terminal_output_list"),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    items(lines, key = { it.id }) { line ->
                        val color = when (line.type) {
                            TerminalLineType.BANNER -> CyberCyan
                            TerminalLineType.COMMAND -> MatrixEmerald
                            TerminalLineType.INFO -> Color(0xFF64B5F6)
                            TerminalLineType.SUCCESS -> MatrixEmerald
                            TerminalLineType.WARN -> TacticalAmber
                            TerminalLineType.ERROR -> CrimsonAlert
                            TerminalLineType.OUTPUT -> Color(0xFFD5E1EE)
                        }
                        Text(
                            text = line.text,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                fontWeight = if (line.type == TerminalLineType.COMMAND || line.type == TerminalLineType.BANNER) {
                                    FontWeight.Bold
                                } else {
                                    FontWeight.Normal
                                },
                            ),
                            color = color,
                        )
                    }
                }
            }
        }

        // Termux-style Extra Keys Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ExtraKeyPill("TAB") { inputText = onAutocomplete(inputText) }
            ExtraKeyPill("CTRL+C", accent = CrimsonAlert) { onCancelTask() }
            ExtraKeyPill("↑") {
                if (commandHistory.isNotEmpty()) {
                    val next = if (historyCursor < 0) commandHistory.lastIndex else (historyCursor - 1).coerceAtLeast(0)
                    historyCursor = next
                    inputText = commandHistory[next]
                }
            }
            ExtraKeyPill("↓") {
                if (commandHistory.isNotEmpty() && historyCursor >= 0) {
                    if (historyCursor < commandHistory.lastIndex) {
                        historyCursor++
                        inputText = commandHistory[historyCursor]
                    } else {
                        historyCursor = -1
                        inputText = ""
                    }
                }
            }
            ExtraKeyPill("| grep ") { inputText += " | grep " }
            ExtraKeyPill("> out.txt") { inputText += " > out.txt" }
            ExtraKeyPill("--deep") { inputText += " --deep" }
            ExtraKeyPill("/") { inputText += "/" }
        }

        // Command Input Prompt
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                prefix = {
                    Text(
                        text = "$promptPath$ ",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = MatrixEmerald,
                    )
                },
                placeholder = {
                    Text(
                        text = copy.terminalInputHint,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = Color(0xFF6B8096),
                    )
                },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("terminal_command_input"),
                shape = RoundedCornerShape(12.dp),
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    color = Color(0xFFEAF2FA),
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (inputText.isNotBlank() && !isBusy) {
                            onSubmitCommand(inputText)
                            inputText = ""
                            historyCursor = -1
                        }
                    }
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = TerminalBg,
                    unfocusedContainerColor = TerminalBg,
                    focusedBorderColor = MatrixEmerald,
                    unfocusedBorderColor = TerminalBorder,
                ),
            )

            Surface(
                modifier = Modifier
                    .size(54.dp)
                    .testTag("terminal_send_button"),
                shape = RoundedCornerShape(12.dp),
                color = if (isBusy) TerminalBorder else MatrixEmerald,
                onClick = {
                    if (inputText.isNotBlank() && !isBusy) {
                        onSubmitCommand(inputText)
                        inputText = ""
                        historyCursor = -1
                    }
                },
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = "Execute command",
                    tint = Color(0xFF05130B),
                    modifier = Modifier.padding(14.dp),
                )
            }
        }
    }
}

@Composable
private fun ExtraKeyPill(
    label: String,
    accent: Color = Color(0xFFD5E1EE),
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() },
        color = Color(0xFF101924),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, TerminalBorder),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
            ),
            color = accent,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
        )
    }
}
