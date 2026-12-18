package com.example.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.feature.OpenHostViewModel
import com.example.feature.components.StudioCard
import com.example.ui.theme.DarkSyntaxPalette
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LightSyntaxPalette
import com.example.ui.theme.StatusErrorCoral
import com.example.ui.theme.StatusOkGreen
import com.example.ui.theme.StatusWarnAmber
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val SUPPORTED_ENCODINGS = listOf("UTF-8", "ISO-8859-1", "US-ASCII", "UTF-16")
private const val MAX_UNDO_STACK = 40

@Composable
fun CodeEditorScreen(
    viewModel: OpenHostViewModel,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val state by viewModel.editorState.collectAsStateWithLifecycle()
    val snapshots by viewModel.snapshots.collectAsStateWithLifecycle()
    val sites by viewModel.sites.collectAsStateWithLifecycle()

    val palette = if (isDark) DarkSyntaxPalette else LightSyntaxPalette
    val verticalScroll = rememberScrollState()
    val horizontalScroll = rememberScrollState()

    var fieldValue by remember { mutableStateOf(TextFieldValue(state.content)) }
    val undoStack = remember { mutableStateListOf<TextFieldValue>() }
    val redoStack = remember { mutableStateListOf<TextFieldValue>() }

    var showFindDialog by remember { mutableStateOf(false) }
    var showHistoryDialog by remember { mutableStateOf(false) }
    var showNewFileDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showEncodingMenu by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }
    var newFileName by remember { mutableStateOf("") }
    var snapshotNote by remember { mutableStateOf("") }

    // Synchronize local TextFieldValue & history stacks only when file/page/snapshot reloads
    LaunchedEffect(state.reloadNonce) {
        val fresh = TextFieldValue(state.content, selection = TextRange.Zero)
        fieldValue = fresh
        undoStack.clear()
        undoStack.add(fresh)
        redoStack.clear()
    }

    val cursorPosition by remember {
        derivedStateOf {
            val pos = fieldValue.selection.start.coerceIn(0, fieldValue.text.length)
            var line = 1
            var lastNewline = -1
            for (i in 0 until pos) {
                if (fieldValue.text[i] == '\n') {
                    line++
                    lastNewline = i
                }
            }
            line to (pos - lastNewline)
        }
    }

    val lineNumbersText by remember {
        derivedStateOf {
            val count = fieldValue.text.count { it == '\n' } + 1
            buildString(count * 4) {
                for (i in 1..count) {
                    append(i)
                    if (i < count) append('\n')
                }
            }
        }
    }

    val syntaxTransformation = remember(state.language, palette) {
        VisualTransformation { text ->
            val styled = SyntaxHighlighter.highlight(text.text, state.language, palette)
            TransformedText(styled, OffsetMapping.Identity)
        }
    }

    val availableFolders = remember(sites) {
        val defaultDir = viewModel.container.storage.defaultSiteDir
        val fromSites = sites.map { File(it.rootPath) }
        (listOf(defaultDir) + fromSites)
            .distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }
    }
    var selectedFolder by remember(availableFolders) {
        mutableStateOf(availableFolders.firstOrNull() ?: viewModel.container.storage.defaultSiteDir)
    }

    fun applyEdit(next: TextFieldValue, pushUndo: Boolean = true) {
        if (state.isLargeFile) {
            // Allow selection changes in read-only paged view, never text mutations
            fieldValue = fieldValue.copy(selection = next.selection, composition = next.composition)
            return
        }
        val normalized = if (next.text.contains('\t')) {
            val replaced = next.text.replace("\t", "  ")
            val addedChars = replaced.length - next.text.length
            val newCursor = (next.selection.end + addedChars).coerceIn(0, replaced.length)
            next.copy(text = replaced, selection = TextRange(newCursor))
        } else next

        val textChanged = normalized.text != fieldValue.text
        if (textChanged && pushUndo) {
            if (undoStack.isEmpty() || undoStack.last().text != fieldValue.text) {
                undoStack.add(fieldValue)
            }
            undoStack.add(normalized)
            while (undoStack.size > MAX_UNDO_STACK) undoStack.removeAt(0)
            redoStack.clear()
        }
        fieldValue = normalized
        if (textChanged) {
            viewModel.onEditorContentChanged(normalized.text)
        }
    }

    if (showDeleteConfirm && state.selectedFile != null) {
        val target = state.selectedFile!!
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.editor_delete_file)) },
            text = { Text(stringResource(R.string.editor_delete_confirm, target.name)) },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.deleteEditorFile(target)
                    showDeleteConfirm = false
                }) { Text(stringResource(R.string.action_delete)) }
            }
        )
    }

    if (showFindDialog) {
        AlertDialog(
            onDismissRequest = { showFindDialog = false },
            title = { Text("${stringResource(R.string.editor_find)} / ${stringResource(R.string.editor_replace)}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = findQuery,
                        onValueChange = { findQuery = it },
                        label = { Text(stringResource(R.string.editor_find)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = replaceQuery,
                        onValueChange = { replaceQuery = it },
                        label = { Text(stringResource(R.string.editor_replace)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    if (findQuery.isNotEmpty()) {
                        val startIdx = fieldValue.selection.end.coerceIn(0, fieldValue.text.length)
                        val found = fieldValue.text.indexOf(findQuery, startIdx)
                            .takeIf { it >= 0 }
                            ?: fieldValue.text.indexOf(findQuery, 0)
                        if (found >= 0) {
                            fieldValue = fieldValue.copy(selection = TextRange(found, found + findQuery.length))
                        } else {
                            viewModel.showToast("No match for \"$findQuery\"")
                        }
                    }
                }) { Text(stringResource(R.string.editor_find)) }
            },
            confirmButton = {
                Button(
                    enabled = !state.isLargeFile && findQuery.isNotEmpty(),
                    onClick = {
                        val replaced = fieldValue.text.replace(findQuery, replaceQuery)
                        applyEdit(TextFieldValue(replaced, TextRange(0)))
                        showFindDialog = false
                    }
                ) { Text(stringResource(R.string.editor_replace)) }
            }
        )
    }

    if (showNewFileDialog) {
        AlertDialog(
            onDismissRequest = { showNewFileDialog = false },
            title = { Text(stringResource(R.string.editor_new_file)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newFileName,
                        onValueChange = { newFileName = it },
                        label = { Text("script.php / page.html") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = stringResource(R.string.editor_target_folder),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        availableFolders.forEach { folder ->
                            FilterChip(
                                selected = selectedFolder.absolutePath == folder.absolutePath,
                                onClick = { selectedFolder = folder },
                                label = { Text(folder.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            )
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewFileDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            confirmButton = {
                Button(
                    enabled = newFileName.isNotBlank(),
                    onClick = {
                        viewModel.createEditorFile(newFileName, selectedFolder)
                        newFileName = ""
                        showNewFileDialog = false
                    }
                ) { Text(stringResource(R.string.action_add)) }
            }
        )
    }

    if (showHistoryDialog) {
        val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()) }
        AlertDialog(
            onDismissRequest = { showHistoryDialog = false },
            title = { Text(stringResource(R.string.editor_history)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (state.selectedFile != null && !state.isLargeFile) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = snapshotNote,
                                onValueChange = { snapshotNote = it },
                                label = { Text(stringResource(R.string.editor_save_note)) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = {
                                viewModel.saveEditorFile(snapshotNote.trim().ifBlank { "Manual save" })
                                snapshotNote = ""
                            }) {
                                Text(stringResource(R.string.action_save))
                            }
                        }
                    }
                    if (snapshots.isEmpty()) {
                        Text(stringResource(R.string.editor_no_history))
                    } else {
                        LazyColumn(
                            modifier = Modifier.heightIn(max = 260.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(snapshots, key = { it.id }) { snap ->
                                StudioCard {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(fmt.format(Date(snap.savedAt)), style = MaterialTheme.typography.labelMedium)
                                            if (snap.note.isNotBlank()) {
                                                Text(
                                                    snap.note,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Text(
                                                "${snap.content.length} chars · ${snap.encoding}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        TextButton(onClick = {
                                            viewModel.restoreSnapshot(snap)
                                            showHistoryDialog = false
                                        }) {
                                            Text(stringResource(R.string.editor_restore))
                                        }
                                        IconButton(onClick = { viewModel.deleteSnapshot(snap.id) }) {
                                            Icon(
                                                Icons.Default.Delete,
                                                contentDescription = stringResource(R.string.action_delete),
                                                tint = StatusErrorCoral,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHistoryDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        // File tabs row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { showNewFileDialog = true },
                modifier = Modifier.testTag("editor_new_file_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.editor_new_file))
            }
            state.files.forEach { file ->
                val selected = state.selectedFile?.canonicalPath == file.canonicalPath
                FilterChip(
                    selected = selected,
                    onClick = { viewModel.openEditorFile(file) },
                    label = {
                        Text(
                            text = if (selected && state.dirty) "${file.name} *" else file.name,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            }
        }

        // Toolbar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    enabled = !state.isLargeFile && undoStack.size > 1,
                    onClick = {
                        if (undoStack.size > 1) {
                            redoStack.add(undoStack.removeAt(undoStack.lastIndex))
                            val prev = undoStack.last()
                            fieldValue = prev
                            viewModel.onEditorContentChanged(prev.text)
                        }
                    }
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Undo,
                        contentDescription = stringResource(R.string.action_undo),
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    enabled = !state.isLargeFile && redoStack.isNotEmpty(),
                    onClick = {
                        if (redoStack.isNotEmpty()) {
                            val next = redoStack.removeAt(redoStack.lastIndex)
                            undoStack.add(next)
                            fieldValue = next
                            viewModel.onEditorContentChanged(next.text)
                        }
                    }
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Redo,
                        contentDescription = stringResource(R.string.action_redo),
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = { showFindDialog = true }) {
                    Icon(Icons.Default.Search, contentDescription = stringResource(R.string.editor_find), modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = { showHistoryDialog = true }) {
                    Icon(Icons.Default.History, contentDescription = stringResource(R.string.editor_history), modifier = Modifier.size(20.dp))
                }
                IconButton(
                    enabled = state.selectedFile != null,
                    onClick = { showDeleteConfirm = true }
                ) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = stringResource(R.string.editor_delete_file),
                        tint = if (state.selectedFile != null) StatusErrorCoral else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = { viewModel.runCurrentPhp() },
                    modifier = Modifier.testTag("run_php_button")
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(2.dp))
                    Text(stringResource(R.string.action_run_php))
                }
                IconButton(
                    onClick = { viewModel.saveEditorFile() },
                    enabled = !state.isLargeFile,
                    modifier = Modifier.testTag("editor_save_button")
                ) {
                    Icon(
                        Icons.Default.Save,
                        contentDescription = stringResource(R.string.action_save),
                        tint = if (state.dirty && !state.isLargeFile) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Error banner
        state.errorMessage?.let { err ->
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = err,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        // Large file paging & read-only banner
        if (state.isLargeFile) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = stringResource(R.string.editor_readonly_large),
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusWarnAmber,
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            enabled = state.currentPage > 0,
                            onClick = { state.selectedFile?.let { viewModel.openEditorFile(it, state.currentPage - 1) } }
                        ) { Text(stringResource(R.string.action_prev)) }
                        Text(
                            stringResource(R.string.editor_page_label, state.currentPage + 1, state.totalPages),
                            style = MaterialTheme.typography.labelMedium
                        )
                        TextButton(
                            enabled = state.currentPage + 1 < state.totalPages,
                            onClick = { state.selectedFile?.let { viewModel.openEditorFile(it, state.currentPage + 1) } }
                        ) { Text(stringResource(R.string.action_next)) }
                    }
                }
            }
        }

        // Native Jetpack Compose Syntax-Highlighted Editor (zero WebView / zero Chromium renderer crashes)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(MaterialTheme.colorScheme.background)
                .verticalScroll(verticalScroll)
        ) {
            // Synchronized line-number gutter
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(min = 44.dp)
                    .background(palette.gutterBg)
                    .padding(horizontal = 8.dp, vertical = 12.dp)
            ) {
                Text(
                    text = lineNumbersText,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        color = palette.lineNumber,
                        textAlign = TextAlign.End
                    ),
                    modifier = Modifier.align(Alignment.TopEnd)
                )
            }

            // Code input canvas with single-pass syntax highlighting
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .horizontalScroll(horizontalScroll)
                    .padding(start = 12.dp, end = 24.dp, top = 12.dp, bottom = 64.dp)
            ) {
                BasicTextField(
                    value = fieldValue,
                    onValueChange = { applyEdit(it) },
                    readOnly = state.isLargeFile,
                    visualTransformation = syntaxTransformation,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        color = palette.foreground
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .widthIn(min = 320.dp)
                        .fillMaxSize()
                        .onPreviewKeyEvent { event ->
                            if (!state.isLargeFile && event.type == KeyEventType.KeyDown && event.key == Key.Tab) {
                                val start = fieldValue.selection.min
                                val end = fieldValue.selection.max
                                val inserted = fieldValue.text.replaceRange(start, end, "  ")
                                applyEdit(TextFieldValue(inserted, TextRange(start + 2)))
                                true
                            } else {
                                false
                            }
                        }
                        .testTag("code_editor_input")
                )
            }
        }

        // Compact status bar (language, cursor, encoding selector, char count)
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = state.language.uppercase(Locale.US),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Ln ${cursorPosition.first}, Col ${cursorPosition.second}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Box {
                    TextButton(
                        onClick = { showEncodingMenu = true },
                        enabled = state.selectedFile != null
                    ) {
                        Text(
                            text = "${stringResource(R.string.editor_encoding)}: ${state.encoding}",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    DropdownMenu(
                        expanded = showEncodingMenu,
                        onDismissRequest = { showEncodingMenu = false }
                    ) {
                        SUPPORTED_ENCODINGS.forEach { enc ->
                            DropdownMenuItem(
                                text = { Text(enc) },
                                onClick = {
                                    showEncodingMenu = false
                                    state.selectedFile?.let { file ->
                                        viewModel.openEditorFile(file, state.currentPage, enc)
                                    }
                                }
                            )
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = "${fieldValue.text.length} ch",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // PHP execution output / diagnostic drawer
        state.phpResult?.let { result ->
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 180.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${stringResource(R.string.editor_output)} · exit ${result.exitCode} · ${result.elapsedMs}ms",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (result.exitCode == 0) StatusOkGreen else StatusErrorCoral
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    LazyColumn {
                        item {
                            val body = buildString {
                                if (result.stdout.isNotBlank()) appendLine(result.stdout)
                                if (result.stderr.isNotBlank()) append(result.stderr)
                            }.ifBlank { "(no output)" }
                            Text(
                                text = body,
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}
