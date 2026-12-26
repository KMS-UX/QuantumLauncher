package com.quantumos.files.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quantumos.appshell.Fonts
import com.quantumos.appshell.rememberFoldState
import com.quantumos.appshell.rememberPaneSplit
import com.quantumos.appshell.Glyph
import com.quantumos.appshell.Phosphor
import com.quantumos.appshell.QuantumIcon
import com.quantumos.files.viewmodel.FileExplorerViewModel
import com.quantumos.files.viewmodel.FileItem
import com.quantumos.appshell.QuantumDialog
import com.quantumos.appshell.QuantumTextField
import com.quantumos.appshell.ButtonEmphasis
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background

/*
 * FilesScreen -- the FILES module's own top-level content, hosted inside AppShell's content slot.
 * Owns FILES's private in-app navigation model (EXPLORER/TERMINAL/DECRYPT/QUARK) -- a docked
 * module is free to have its own internal screens/tabs; this is NOT the launcher's HOME/APPS/
 * STATUS/LOG channel strip, which is launcher-only chrome owned by :app-shell.
 *
 * All private chrome from the standalone app (opaque nameplate header, corner registration marks,
 * bottom tab Surface with elevation, the whole-screen CRT flicker rememberInfiniteTransition, the
 * PIN-lock security overlay, the FloatingQuarkWidget, and the roll-down VitalityPanel) is deleted
 * outright -- replaced by :app-shell's shared chrome (Core Apps Fix-Pass, Decision 86).
 */
enum class FileChannel { EXPLORER, TERMINAL, DECRYPTOR, QUARK_CHAT }

@Composable
fun FilesScreen(
    viewModel: FileExplorerViewModel,
    themeColor: Color,
    dimColor: Color,
    contentPadding: PaddingValues
) {
    var activeChannel by remember { mutableStateOf(FileChannel.EXPLORER) }

    var showNewDirDialog by remember { mutableStateOf(false) }
    var showNewFileDialog by rememberSaveable { mutableStateOf(false) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var pendingDeleteFile by remember { mutableStateOf<FileItem?>(null) }

    // Saveable, because turning the phone must not throw away a note that's being typed.
    var inputDirName by rememberSaveable { mutableStateOf("") }
    var inputFileName by rememberSaveable { mutableStateOf("") }
    var inputFileContent by rememberSaveable { mutableStateOf("") }
    var refusedName by rememberSaveable { mutableStateOf<String?>(null) }

    /*
     * BACK, AND WHY IT HAD TO BE HERE (Fold 6, Checkpoint beta).
     *
     * The docking convention says a docked module adds no BackHandler -- the Shell owns back, the
     * gesture finishes the Activity and the still-live launcher is underneath on HOME. That is right
     * for a module with ONE screen. FILES is not one: it has four channels, three modals, a
     * directory tree it walks into, and a document viewer that REPLACES the grid on a single pane.
     * With no handler, every one of those depths shared the same exit -- the whole module -- and the
     * Director found the sharpest case first: open a document, and there is no way back to the
     * directory it came from.
     *
     * ONE handler for the whole module rather than one per screen. Compose dispatches to the most
     * recently registered enabled handler, which makes several nested handlers a priority question
     * answered by composition order -- exactly the kind of thing that works until a screen is added.
     * This is the only place that can see all four depths at once, so the routing is written out
     * where it can be read.
     *
     * The last rung deliberately falls THROUGH: at the archive root, on EXPLORER, with nothing open,
     * back is disabled and the Shell's behaviour is untouched. The way out of FILES is still the way
     * out of FILES.
     */
    val fold by rememberFoldState()
    val split = rememberPaneSplit(fold)
    // `canNavigateUp` is a plain getter over a StateFlow, so it cannot invalidate anything by
    // itself. Collecting the path here is what makes this handler recompose when the Operator walks
    // into a sub-sector -- the value is unused; the SUBSCRIPTION is the point.
    @Suppress("UNUSED_VARIABLE")
    val currentPath by viewModel.currentPath.collectAsState()
    val askingDiscard = viewModel.waitingForDiscard != null
    val terminalPurge = viewModel.waitingForPurge
    val dialogUp = showNewDirDialog || showNewFileDialog || showDeleteConfirmDialog ||
        askingDiscard || terminalPurge != null
    val onExplorer = activeChannel == FileChannel.EXPLORER
    // With two panes the grid is on screen beside the document, so back means "go up a sector",
    // not "close the thing you can still see".
    val documentBlocksTheGrid = onExplorer && viewModel.selectedFile != null && !split.isDual
    val canUp = onExplorer && viewModel.canNavigateUp

    BackHandler(
        enabled = dialogUp || (onExplorer && viewModel.isEditingFile) ||
            documentBlocksTheGrid || canUp || !onExplorer
    ) {
        when {
            // Innermost first. A modal is a question; back answers it "no".
            askingDiscard -> viewModel.answerDiscard(discard = false)
            terminalPurge != null -> viewModel.answerPurge(purge = false)
            dialogUp -> {
                showNewDirDialog = false
                showNewFileDialog = false
                showDeleteConfirmDialog = false
                pendingDeleteFile = null
            }
            // Editing is a deeper state than viewing: leave the editor, keep the document open.
            // Same call the ABORT control makes, so the two cannot drift apart.
            onExplorer && viewModel.isEditingFile -> viewModel.abortEdits()
            documentBlocksTheGrid -> viewModel.closeFile()
            canUp -> viewModel.navigateUp()
            // A side channel returns to the explorer rather than out of the module -- the same
            // shape as backing out of the document, one level up.
            else -> activeChannel = FileChannel.EXPLORER
        }
    }

    // Box, not a bare Column: the dialogs below are IN-TREE overlays now rather than Material
    // AlertDialogs, and an overlay declared as a sibling of a Column would be laid out in the column
    // flow instead of on top of it. See QuantumDialog's own note on why they are not platform
    // Dialog windows -- a second window escapes the CRT treatment and the field-unit display.
    Box(Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
    ) {
        // Internal channel strip -- FILES's own tabs, terse phosphor microcopy, no Material bottom
        // navigation bar/elevation.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            ChannelTabButton(
                label = "EXPLORER",
                glyph = Glyph.Folder,
                isActive = activeChannel == FileChannel.EXPLORER,
                color = themeColor,
                onClick = { activeChannel = FileChannel.EXPLORER }
            )
            ChannelTabButton(
                label = "TERMINAL",
                glyph = Glyph.Terminal,
                isActive = activeChannel == FileChannel.TERMINAL,
                color = themeColor,
                onClick = { activeChannel = FileChannel.TERMINAL }
            )
            ChannelTabButton(
                label = "DECRYPT",
                glyph = Glyph.Decrypt,
                isActive = activeChannel == FileChannel.DECRYPTOR,
                color = themeColor,
                onClick = { activeChannel = FileChannel.DECRYPTOR }
            )
            ChannelTabButton(
                label = "QUARK",
                glyph = Glyph.QuarkChat,
                isActive = activeChannel == FileChannel.QUARK_CHAT,
                color = themeColor,
                onClick = { activeChannel = FileChannel.QUARK_CHAT }
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            when (activeChannel) {
                FileChannel.EXPLORER -> ExplorerView(
                    viewModel = viewModel,
                    primaryColor = themeColor,
                    dimColor = dimColor,
                    onDecryptRequested = { activeChannel = FileChannel.DECRYPTOR },
                    onNewDirClick = { showNewDirDialog = true },
                    onNewFileClick = { showNewFileDialog = true },
                    onDeleteRequested = { file ->
                        pendingDeleteFile = file
                        showDeleteConfirmDialog = true
                    }
                )
                FileChannel.TERMINAL -> TerminalView(
                    viewModel = viewModel,
                    primaryColor = themeColor,
                    dimColor = dimColor
                )
                FileChannel.DECRYPTOR -> DecryptorView(
                    viewModel = viewModel,
                    primaryColor = themeColor,
                    dimColor = dimColor
                )
                FileChannel.QUARK_CHAT -> QuarkChatView(
                    viewModel = viewModel,
                    primaryColor = themeColor,
                    dimColor = dimColor
                )
            }
        }
    }

    if (showNewDirDialog) {
        NewDirDialog(
            themeColor = themeColor,
            dimColor = dimColor,
            name = inputDirName,
            onNameChange = { inputDirName = it },
            onConfirm = {
                if (inputDirName.isNotBlank()) {
                    if (viewModel.createDirectory(inputDirName.trim())) {
                        inputDirName = ""
                        refusedName = null
                        showNewDirDialog = false
                    } else {
                        refusedName = inputDirName.trim()
                    }
                }
            },
            refused = refusedName,
            onDismiss = { showNewDirDialog = false; refusedName = null }
        )
    }

    if (showNewFileDialog) {
        NewFileDialog(
            themeColor = themeColor,
            dimColor = dimColor,
            name = inputFileName,
            content = inputFileContent,
            onNameChange = { inputFileName = it },
            onContentChange = { inputFileContent = it },
            onConfirm = {
                if (inputFileName.isNotBlank()) {
                    // The text is cleared only once the file exists.
                    if (viewModel.createNewFile(inputFileName.trim(), inputFileContent)) {
                        inputFileName = ""
                        inputFileContent = ""
                        refusedName = null
                        showNewFileDialog = false
                    } else {
                        refusedName = inputFileName.trim()
                    }
                }
            },
            refused = refusedName,
            onDismiss = { showNewFileDialog = false; refusedName = null }
        )
    }

    if (showDeleteConfirmDialog) {
        DeleteConfirmDialog(
            dimColor = dimColor,
            fileName = pendingDeleteFile?.name.orEmpty(),
            onConfirm = {
                pendingDeleteFile?.let { viewModel.deleteFileItem(it) }
                showDeleteConfirmDialog = false
                pendingDeleteFile = null
            },
            onDismiss = { showDeleteConfirmDialog = false }
        )
    }

    if (terminalPurge != null) {
        DeleteConfirmDialog(
            dimColor = dimColor,
            fileName = terminalPurge.name,
            onConfirm = { viewModel.answerPurge(purge = true) },
            onDismiss = { viewModel.answerPurge(purge = false) }
        )
    }

    if (askingDiscard) {
        QuantumDialog(
            title = "UNSAVED EDITS",
            color = Phosphor.Warn,
            dimColor = dimColor,
            font = Fonts.ChakraPetch,
            message = "'${viewModel.selectedFile?.name.orEmpty()}' HAS EDITS THAT AREN'T SAVED. DISCARD THEM?",
            actions = {
                Action("KEEP EDITING", Phosphor.Warn, dimColor, Fonts.ChakraPetch, ButtonEmphasis.SECONDARY) {
                    viewModel.answerDiscard(discard = false)
                }
                Action("DISCARD", Phosphor.Warn, dimColor, Fonts.ChakraPetch, ButtonEmphasis.WARN) {
                    viewModel.answerDiscard(discard = true)
                }
            }
        )
    }
    }
}

@Composable
fun ChannelTabButton(
    label: String,
    glyph: Glyph,
    isActive: Boolean,
    color: Color,
    onClick: () -> Unit
) {
    val alpha = if (isActive) 1f else 0.5f
    val background = if (isActive) color.copy(alpha = 0.15f) else Color.Transparent

    // Was a Material `Surface(onClick, shape = RoundedCornerShape(4.dp))`: a rounded pill that also
    // brought Material's ripple. CutCornerShape and no indication -- the tab's own lit/unlit state is
    // the feedback, and a ripple is interpolated motion on a stepped-motion OS.
    Box(
        modifier = Modifier
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .background(background, CutCornerShape(4.dp))
            .clickable(indication = null, interactionSource = null) { onClick() }
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            QuantumIcon(glyph, tint = color.copy(alpha = alpha), size = 20.dp)
            Text(
                text = label,
                fontFamily = Fonts.ChakraPetch,
                fontSize = 9.sp,
                color = color.copy(alpha = alpha)
            )
        }
    }
}

/*
 * FILES's three modals, rebuilt on the house `QuantumDialog` (Fold 6 round 4).
 *
 * They were Material3 `AlertDialog`s, which `CLAUDE.md` rules out by name -- "No Material-default
 * app bars/FABs/dialogs". Recolouring one with `containerColor = Phosphor.Crt` does not make it
 * house: it keeps Material's rounded container, its 24dp shape, its own title/text/button slots and
 * typographic scale, and -- the part that actually mattered -- it opens a REAL PLATFORM WINDOW, so
 * it renders outside the CRT falloff and outside `engageFieldUnitDisplay()`. That is the same class
 * of defect as the system bars the first hardware pass found on every surface.
 *
 * Their text fields were Material `OutlinedTextField`s: rounded outline, plus a label that ANIMATES
 * from placeholder into a notch in the border. An animating label is interpolated motion on an idle
 * control, which the house style rules out twice over.
 */
@Composable
private fun NewDirDialog(
    themeColor: Color,
    dimColor: Color,
    name: String,
    onNameChange: (String) -> Unit,
    onConfirm: () -> Unit,
    refused: String?,
    onDismiss: () -> Unit
) {
    QuantumDialog(
        title = "ALLOCATE SUB-SECTOR",
        color = themeColor,
        dimColor = dimColor,
        font = Fonts.ChakraPetch,
        message = refused?.let { "'$it' WAS REFUSED. IT MAY EXIST ALREADY." },
        content = {
            QuantumTextField(
                value = name,
                onValueChange = onNameChange,
                color = themeColor,
                dimColor = dimColor,
                font = Fonts.ChakraPetch,
                label = "DIRECTORY NAME",
                placeholder = "sub-sector",
            )
        },
        actions = {
            Action("ABORT", themeColor, dimColor, Fonts.ChakraPetch, ButtonEmphasis.SECONDARY) { onDismiss() }
            Action(
                "ALLOCATE", themeColor, dimColor, Fonts.ChakraPetch,
                enabled = name.isNotBlank(),
            ) { onConfirm() }
        }
    )
}

@Composable
private fun NewFileDialog(
    themeColor: Color,
    dimColor: Color,
    name: String,
    content: String,
    onNameChange: (String) -> Unit,
    onContentChange: (String) -> Unit,
    onConfirm: () -> Unit,
    refused: String?,
    onDismiss: () -> Unit
) {
    QuantumDialog(
        title = "ALLOCATE LOG ARCHIVE",
        color = themeColor,
        dimColor = dimColor,
        font = Fonts.ChakraPetch,
        message = refused?.let { "'$it' WAS REFUSED. IT MAY EXIST ALREADY. YOUR TEXT IS STILL HERE." },
        content = {
            Column {
                QuantumTextField(
                    value = name,
                    onValueChange = onNameChange,
                    color = themeColor,
                    dimColor = dimColor,
                    font = Fonts.ChakraPetch,
                    label = "FILE NAME",
                    placeholder = "log.txt",
                )
                Spacer(Modifier.height(10.dp))
                QuantumTextField(
                    value = content,
                    onValueChange = onContentChange,
                    color = themeColor,
                    dimColor = dimColor,
                    font = Fonts.ChakraPetch,
                    label = "ARCHIVE DATA",
                    singleLine = false,
                    minHeight = 100.dp,
                )
            }
        },
        actions = {
            Action("ABORT", themeColor, dimColor, Fonts.ChakraPetch, ButtonEmphasis.SECONDARY) { onDismiss() }
            Action(
                "ALLOCATE", themeColor, dimColor, Fonts.ChakraPetch,
                enabled = name.isNotBlank(),
            ) { onConfirm() }
        }
    )
}

@Composable
private fun DeleteConfirmDialog(
    dimColor: Color,
    fileName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    // The destructive action is the ONLY thing on --warn here. The old version painted the title,
    // the body text and the confirm button all warn-red, which spends the alert colour on prose and
    // leaves nothing louder for the button that actually erases something.
    QuantumDialog(
        title = "PURGE SECTOR",
        color = Phosphor.Warn,
        dimColor = dimColor,
        font = Fonts.ChakraPetch,
        message = "PERMANENTLY ERASE '$fileName' FROM SECTOR MEMORY? THIS CANNOT BE UNDONE.",
        actions = {
            Action("ABORT", Phosphor.Warn, dimColor, Fonts.ChakraPetch, ButtonEmphasis.SECONDARY) { onDismiss() }
            Action("PURGE", Phosphor.Warn, dimColor, Fonts.ChakraPetch, ButtonEmphasis.WARN) { onConfirm() }
        }
    )
}
