package com.quantumos.files.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quantumos.appshell.Fonts
import com.quantumos.appshell.Glyph
import com.quantumos.appshell.Phosphor
import com.quantumos.appshell.QuantumIcon
import com.quantumos.files.viewmodel.FileExplorerViewModel
import com.quantumos.files.viewmodel.FileItem
import com.quantumos.appshell.GlyphLabel
import com.quantumos.appshell.QuantumButton
import com.quantumos.appshell.ButtonEmphasis
import com.quantumos.appshell.TwoPane
import com.quantumos.appshell.rememberFoldState
import com.quantumos.files.storage.TextCodec
import com.quantumos.appshell.rememberPaneSplit
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.foundation.clickable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.border
import androidx.compose.foundation.background

/*
 * ExplorerView -- ported from the standalone app's ExplorerView (same domain logic, restyled onto
 * :app-shell's Phosphor tokens/Chakra Petch font instead of hardcoded hex + FontFamily.Monospace).
 * The generic/unrestricted file browser behavior (raw path breadcrumb, NEW SECTOR/ALLOCATE FILE
 * actions that can create arbitrary folders/files anywhere) is kept exactly as-is (fix-pass §5).
 * Row icons now come from the shared QuantumIcons house set (Core Apps Polish Pass §2) -- the four
 * seeded top-level categories (FIELD-LOGS/CAPTURES/COMMS-CACHE/MAPS) get their own glyph, any other
 * directory falls back to the generic Folder glyph.
 */
private fun categoryGlyph(dirName: String): Glyph = when (dirName) {
    "FIELD-LOGS" -> Glyph.CategoryFieldLogs
    "CAPTURES" -> Glyph.CategoryCaptures
    "COMMS-CACHE" -> Glyph.CategoryCommsCache
    "MAPS" -> Glyph.CategoryMaps
    else -> Glyph.Folder
}
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ExplorerView(
    viewModel: FileExplorerViewModel,
    primaryColor: Color,
    dimColor: Color,
    onDecryptRequested: () -> Unit,
    onNewDirClick: () -> Unit,
    onNewFileClick: () -> Unit,
    onDeleteRequested: (FileItem) -> Unit
) {
    val files by viewModel.files.collectAsState()
    val path by viewModel.currentPath.collectAsState()

    val currentSelected = viewModel.selectedFile

    /*
     * TWO-PANE REFLOW (Director's build, after QUARK).
     *
     * FILES is the textbook case and it was already written as one: the whole view is
     * `if (selected != null) document else explorer`, which is list-then-detail navigation spelled
     * out. On a wide surface that navigation is the only thing standing between the Operator and
     * seeing both at once -- opening a document replaces the grid, so checking the next file means
     * closing this one.
     *
     * Two panes turn the same two branches into two places. Neither branch is rewritten: they were
     * lifted into `DocumentPane` and `SectorPane` verbatim, and the compact path below calls them in
     * exactly the order the single view used to. That is deliberate -- the grid and the editor both
     * passed on hardware, and a reflow should move tested content, not re-author it.
     */
    val fold by rememberFoldState()
    val split = rememberPaneSplit(fold)

    if (split.isDual) {
        TwoPane(
            split = split,
            primary = {
                SectorPane(
                    viewModel = viewModel,
                    files = files,
                    primaryColor = primaryColor,
                    dimColor = dimColor,
                    onNewDirClick = onNewDirClick,
                    onNewFileClick = onNewFileClick,
                    onDeleteRequested = onDeleteRequested,
                )
            },
            secondary = {
                if (currentSelected != null) {
                    DocumentPane(
                        viewModel = viewModel,
                        currentSelected = currentSelected,
                        primaryColor = primaryColor,
                        dimColor = dimColor,
                        onDecryptRequested = onDecryptRequested,
                        // Two panes: the grid is already beside the document, so CLOSE would only
                        // empty half the screen. The way out is to pick another entry.
                        showClose = false,
                    )
                } else {
                    // An empty pane is a question the Operator cannot answer -- "is this broken, or
                    // is there nothing here". Same rule the modules landed on last round: an absent
                    // thing is a state to report, not a blank to leave.
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                "NO DOCUMENT LOADED",
                                color = dimColor,
                                fontFamily = Fonts.ChakraPetch,
                                fontSize = 13.sp,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                "SELECT A SECTOR ENTRY",
                                color = dimColor.copy(alpha = 0.7f),
                                fontFamily = Fonts.ChakraPetch,
                                fontSize = 10.sp,
                            )
                        }
                    }
                }
            },
        )
        return
    }

    if (currentSelected != null) {
        DocumentPane(
            viewModel = viewModel,
            currentSelected = currentSelected,
            primaryColor = primaryColor,
            dimColor = dimColor,
            onDecryptRequested = onDecryptRequested,
            // Single pane: the document REPLACED the grid, so this is the only way back to it.
            showClose = true,
        )
    } else {
        SectorPane(
            viewModel = viewModel,
            files = files,
            primaryColor = primaryColor,
            dimColor = dimColor,
            onNewDirClick = onNewDirClick,
            onNewFileClick = onNewFileClick,
            onDeleteRequested = onDeleteRequested,
        )
    }
}

/** The document viewer/editor. Lifted unchanged out of ExplorerView's `selected != null` branch. */
@Composable
private fun DocumentPane(
    viewModel: FileExplorerViewModel,
    currentSelected: FileItem,
    primaryColor: Color,
    dimColor: Color,
    onDecryptRequested: () -> Unit,
    showClose: Boolean,
) {

    // Detailed document viewer/editor mode.
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "SECTOR: ${currentSelected.name}",
                fontFamily = Fonts.ChakraPetch,
                fontSize = 14.sp,
                color = primaryColor
            )

            // House pressables (Fold 6 round 4). These were Material `Button`s wearing a border
            // and a 10-20% tinted `containerColor` -- which still brought Material's ripple,
            // elevation, minimum height, content padding and fully-rounded shape. The SAVE one
            // was worse: a SOLID phosphor fill with CRT-black text, the only filled button in
            // the OS, and the house language is border-and-ground everywhere else.
            Row {
                if (!viewModel.isEditingFile) {
                    /*
                     * CLOSE — the way back to the sector (Fold 6, Checkpoint beta).
                     *
                     * This row had EDIT, DECRYPT AI, SAVE and ABORT and nothing that meant "done".
                     * On one pane the document replaces the grid, so an Operator who opened a file
                     * had no route back to the directory at all: the back gesture went past FILES
                     * and finished the Activity onto HOME. Reads as UP's sibling and uses the same
                     * Back glyph, because it is the same idea one level down.
                     */
                    if (showClose) {
                        QuantumButton(
                            "CLOSE", primaryColor, dimColor, Fonts.ChakraPetch,
                            glyph = Glyph.Back,
                            emphasis = ButtonEmphasis.SECONDARY,
                        ) { viewModel.closeFile() }
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    QuantumButton(
                        "EDIT", primaryColor, dimColor, Fonts.ChakraPetch,
                        enabled = viewModel.isDocumentEditable,
                    ) { viewModel.startEditing() }
                    Spacer(modifier = Modifier.width(8.dp))
                    QuantumButton(
                        "DECRYPT AI", primaryColor, dimColor, Fonts.ChakraPetch,
                    ) {
                        viewModel.triggerDeepDecrypt(currentSelected, viewModel.fileContentText)
                        onDecryptRequested()
                    }
                } else {
                    // SAVE is the committing action, so it takes the bracket emphasis the house
                    // uses for "this is the one" rather than a solid fill.
                    QuantumButton(
                        "SAVE", primaryColor, dimColor, Fonts.ChakraPetch, bracketed = true,
                        enabled = !viewModel.isSaving,
                    ) { viewModel.saveOpenFile() }
                    Spacer(modifier = Modifier.width(8.dp))
                    QuantumButton(
                        "ABORT", primaryColor, dimColor, Fonts.ChakraPetch,
                        emphasis = ButtonEmphasis.SECONDARY,
                        enabled = !viewModel.isSaving,
                    ) { viewModel.abortEdits() }
                }
            }
        }

        viewModel.saveProblem?.let {
            Text(
                "NOT SAVED // $it // YOUR EDITS ARE HERE",
                color = Phosphor.Warn,
                fontFamily = Fonts.ChakraPetch,
                fontSize = 10.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            color = Phosphor.Crt,
            border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.5f))
        ) {
            if (viewModel.isEditingFile) {
                // Was an OutlinedTextField with both border colours forced to Transparent and
                // five colour overrides -- i.e. a Material control being argued out of looking
                // like one, and still keeping its own minimum height and content padding. The
                // panel it sits in already draws the border. BasicTextField is what was wanted.
                BasicTextField(
                    value = viewModel.fileContentText,
                    onValueChange = { viewModel.fileContentText = it },
                    textStyle = androidx.compose.ui.text.TextStyle(
                        fontFamily = Fonts.ChakraPetch,
                        fontSize = 13.sp,
                        color = primaryColor,
                        lineHeight = 20.sp
                    ),
                    cursorBrush = SolidColor(primaryColor),
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                )
            } else {
                // Line by line, so a long file draws only what is on screen.
                val lines = remember(viewModel.fileContentText) { TextCodec.linesToShow(viewModel.fileContentText) }
                LazyColumn(modifier = Modifier.padding(16.dp)) {
                    items(lines) { line ->
                        Text(
                            text = line,
                            fontFamily = Fonts.ChakraPetch,
                            fontSize = 13.sp,
                            color = primaryColor,
                            lineHeight = 20.sp
                        )
                    }
                }
            }
        }
    }
}


/** The directory grid and its rail. Lifted unchanged out of ExplorerView's `else` branch. */
@Composable
private fun SectorPane(
    viewModel: FileExplorerViewModel,
    files: List<FileItem>,
    primaryColor: Color,
    dimColor: Color,
    onNewDirClick: () -> Unit,
    onNewFileClick: () -> Unit,
    onDeleteRequested: (FileItem) -> Unit,
) {

    // Directory explorer file-list view.
    Column(modifier = Modifier.fillMaxSize()) {
        /*
         * Root selector (round 7). ARCHIVE is the app's own corpus and is always present;
         * DEVICE is real storage and only exists once the Operator has granted a tree through
         * the system folder picker.
         *
         * MOUNT is deliberately an explicit act rather than something demanded on first launch:
         * FILES is fully usable on the archive with no permission at all, and asking for access
         * to someone's storage before showing them anything is how a field tool loses trust.
         */
        val deviceGranted by viewModel.deviceRootGranted.collectAsState()
        val onDevice by viewModel.useDeviceRoot.collectAsState()
        val treePicker = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocumentTree()
        ) { uri -> uri?.let { viewModel.onDeviceTreeGranted(it) } }

        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RootTab("ARCHIVE", !onDevice, primaryColor, dimColor, Modifier.weight(1f)) {
                viewModel.setUseDeviceRoot(false)
            }
            if (deviceGranted) {
                RootTab("DEVICE", onDevice, primaryColor, dimColor, Modifier.weight(1f)) {
                    viewModel.setUseDeviceRoot(true)
                }
                // REMOUNT (round 8). Once a tree was granted the picker vanished, so there was
                // no way to point FILES at a DIFFERENT folder -- the Operator was stuck with
                // whatever they chose first. Offered whenever DEVICE is the active root.
                if (onDevice) {
                    QuantumButton(
                        "REMOUNT", primaryColor, dimColor, Fonts.ChakraPetch,
                        emphasis = ButtonEmphasis.SECONDARY,
                        fontSize = 10.sp,
                    ) { treePicker.launch(null) }
                }
            } else {
                QuantumButton(
                    "MOUNT DEVICE", primaryColor, dimColor, Fonts.ChakraPetch,
                    glyph = Glyph.Folder,
                    fontSize = 10.sp,
                    modifier = Modifier.weight(1f),
                ) { treePicker.launch(null) }
            }
        }

        // Real storage can hand back a read-only tree. Say so rather than offering write
        // controls that fail silently.
        if (onDevice && !viewModel.isListing && !viewModel.activeRootWritable) {
            Text(
                "READ-ONLY GRANT — WRITE CONTROLS DISABLED",
                color = Phosphor.Warn,
                fontFamily = Fonts.ChakraPetch,
                fontSize = 9.sp,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                // Was hardcoded "/QUANTUM$path". With two roots the header has to ask the
                // backend where it is -- a document URI is not a path and cannot be printed as
                // one, and the archive prefix would be an outright lie on the DEVICE root.
                text = "SECTOR: " + viewModel.displayPath,
                fontFamily = Fonts.ChakraPetch,
                fontSize = 13.sp,
                color = primaryColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            if (viewModel.canNavigateUp) {
                // Was a Material TextButton: ripple, its own 48dp minimum height and its
                // own content padding, none of which the rest of this header row uses.
                Box(
                    Modifier
                        .clickable(indication = null, interactionSource = null) {
                            viewModel.navigateUp()
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    GlyphLabel(
                        Glyph.Back, "UP", primaryColor, Fonts.ChakraPetch,
                        fontSize = 11.sp, iconSize = 11.dp, trailing = true,
                    )
                }
            }
        }

        if (!onDevice && viewModel.rescuedCount > 0) {
            Text(
                "RESCUED HOLDS ${viewModel.rescuedCount} UNSAVED OR OLD VERSIONS",
                color = dimColor,
                fontFamily = Fonts.ChakraPetch,
                fontSize = 10.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        viewModel.openProblem?.let {
            Text(
                it,
                color = Phosphor.Warn,
                fontFamily = Fonts.ChakraPetch,
                fontSize = 10.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (viewModel.isListing) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "READING SECTOR",
                        color = dimColor,
                        fontFamily = Fonts.ChakraPetch,
                        fontSize = 14.sp
                    )
                }
            } else if (files.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "EMPTY SECTOR GRID",
                        color = dimColor,
                        fontFamily = Fonts.ChakraPetch,
                        fontSize = 14.sp
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 140.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(files) { file ->
                        FileGridCard(
                            file = file,
                            primaryColor = primaryColor,
                            dimColor = dimColor,
                            onClick = {
                                if (file.isDirectory) {
                                    viewModel.navigateToDir(file.path)
                                } else {
                                    viewModel.openFile(file)
                                }
                            },
                            onDelete = { onDeleteRequested(file) }
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Action rail -- NEW SECTOR / ALLOCATE FILE, unrestricted (fix-pass §5).
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            QuantumButton(
                "NEW SECTOR", primaryColor, dimColor, Fonts.ChakraPetch,
                glyph = Glyph.Folder,
                modifier = Modifier.weight(1f),
                fontSize = 12.sp,
                enabled = viewModel.activeRootWritable,
                onClick = onNewDirClick,
            )
            QuantumButton(
                "ALLOCATE FILE", primaryColor, dimColor, Fonts.ChakraPetch,
                glyph = Glyph.FileDoc,
                modifier = Modifier.weight(1f),
                fontSize = 12.sp,
                enabled = viewModel.activeRootWritable,
                onClick = onNewFileClick,
            )
        }
    }
}


@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileGridCard(
    file: FileItem,
    primaryColor: Color,
    dimColor: Color,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    // No onClick on the Surface itself: it took every touch, so the long press never arrived.
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(110.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onDelete
            ),
        color = Phosphor.Crt,
        border = BorderStroke(1.dp, primaryColor.copy(alpha = 0.4f)),
        // 8dp rounded was the roundest shape in the OS; the house corner is a 4dp CUT.
        shape = CutCornerShape(4.dp)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                QuantumIcon(
                    glyph = if (file.isDirectory) categoryGlyph(file.name) else Glyph.FileDoc,
                    tint = primaryColor,
                    size = 24.dp
                )

                Text(
                    text = file.permissions,
                    fontFamily = Fonts.ChakraPetch,
                    fontSize = 9.sp,
                    color = dimColor
                )
            }

            Column {
                Text(
                    text = file.name,
                    fontFamily = Fonts.ChakraPetch,
                    fontSize = 11.sp,
                    color = primaryColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                val desc = if (file.isDirectory) "SUB-SECTOR" else "${file.size} Bytes"
                Text(
                    text = desc,
                    fontFamily = Fonts.ChakraPetch,
                    fontSize = 9.sp,
                    color = dimColor
                )
            }
        }
    }
}

@Composable
private fun RootTab(
    label: String,
    active: Boolean,
    bright: Color,
    dim: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .border(1.dp, if (active) bright else dim, CutCornerShape(4.dp))
            .background(if (active) bright.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(indication = null, interactionSource = null) { onClick() }
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (active) "[$label]" else label,
            color = if (active) bright else dim,
            fontFamily = Fonts.ChakraPetch,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}
