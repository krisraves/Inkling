package com.krisraves.inkling

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.InvertColors
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush as GBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke as DStroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Tab(val label: String, val icon: ImageVector)
private val TABS = listOf(
    Tab("Sketch", Icons.Filled.Edit), Tab("Notes", Icons.Filled.Description),
    Tab("Voice", Icons.Filled.Mic), Tab("Colors", Icons.Filled.Palette),
)

@Composable
fun Editor(idea: Idea, onClose: () -> Unit, onOpen: (Idea) -> Unit) {
    val ctx = LocalContext.current
    val sketch = remember(idea.id) { SketchState(idea) }
    var tab by rememberSaveable(idea.id) { mutableStateOf(if (idea.hasSketch() || idea.notes.isBlank()) 0 else 1) }
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    // Autosave shortly after every change.
    LaunchedEffect(idea.id) {
        snapshotFlow { idea.rev }.drop(1).collectLatest { delay(500); Store.save(idea) }
    }
    val close = {
        Player.stop()
        if (idea.isEmpty()) Store.delete(idea) else { writeThumb(idea); Store.save(idea) }
        onClose()
    }
    BackHandler(onBack = close)
    DisposableEffect(idea.id) { onDispose { Player.stop(); if (Store.ideas.contains(idea)) Store.save(idea) } }

    Scaffold(
        containerColor = Bg,
        topBar = {
            Column(Modifier.statusBarsPadding()) {
                Row(Modifier.padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to ideas", tint = InkC) }
                    BasicTextField(
                        value = idea.title, onValueChange = { idea.title = it; idea.touch() }, singleLine = true,
                        textStyle = TextStyle(color = InkC, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold),
                        cursorBrush = SolidColor(Hl), modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                        decorationBox = { inner ->
                            Box {
                                if (idea.title.isEmpty()) Text("Untitled idea", color = Color(0xFF5D5866), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                                inner()
                            }
                        },
                    )
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Idea options", tint = InkC) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Save sketch to gallery") }, onClick = {
                                menu = false
                                toast(ctx, if (saveSketchToGallery(ctx, idea)) "Saved to Pictures/Inkling" else "Couldn't save the image")
                            })
                            DropdownMenuItem(text = { Text("Duplicate idea") }, onClick = {
                                menu = false
                                Store.save(idea); writeThumb(idea)
                                val copy = Store.duplicate(idea)
                                writeThumb(copy)
                                onOpen(copy)
                                toast(ctx, "Duplicated")
                            })
                            DropdownMenuItem(text = { Text("Delete idea", color = Color(0xFFFF7A66)) }, onClick = { menu = false; confirmDelete = true })
                        }
                    }
                }
                HorizontalDivider(color = Line)
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF121015)) {
                TABS.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i, onClick = { tab = i },
                        icon = {
                            if (i == 2 && idea.memos.isNotEmpty()) {
                                BadgedBox(badge = { Badge(containerColor = RedPen) { Text("${idea.memos.size}") } }) { Icon(t.icon, null) }
                            } else Icon(t.icon, null)
                        },
                        label = { Text(t.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Hl, selectedTextColor = Hl, indicatorColor = Hl.copy(alpha = .14f),
                            unselectedIconColor = Muted, unselectedTextColor = Muted,
                        ),
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> SketchTab(sketch)
                1 -> NotesTab(idea)
                2 -> VoiceTab(idea)
                else -> ColorsTab(idea)
            }
        }
    }

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete this idea?") },
        text = { Text("The sketch, notes, photos and voice memos will be removed for good.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; Player.stop(); Store.delete(idea); onClose() }) { Text("Delete", color = Color(0xFFFF7A66)) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}

/* ------------------------------ Sketch ------------------------------ */

@Composable
fun ToolBtn(on: Boolean, desc: String, enabled: Boolean = true, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(if (on) InkC else Panel)
            .clickable(enabled = enabled, onClickLabel = desc, onClick = onClick).alpha(if (enabled) 1f else .3f),
        contentAlignment = Alignment.Center,
    ) { CompositionLocalProvider(LocalContentColor provides if (on) Bg else InkC) { content() } }
}

@Composable
fun EraserIcon() {
    val c = LocalContentColor.current
    Canvas(Modifier.size(22.dp).rotate(-40f)) {
        val w = size.width * .9f
        val h = size.height * .48f
        val tl = Offset((size.width - w) / 2, (size.height - h) / 2)
        drawRoundRect(c, tl, Size(w, h), CornerRadius(4.dp.toPx()), style = DStroke(2.dp.toPx()))
        drawLine(c, Offset(tl.x + w * .42f, tl.y), Offset(tl.x + w * .42f, tl.y + h), 2.dp.toPx())
    }
}

/** One color in the row under the canvas: a shared pen slot, a palette color, or the current one-off color. */
private data class Slot(val color: Int, val kind: String, val index: Int)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SketchTab(st: SketchState) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val idea = st.idea
    var picker by remember { mutableStateOf(false) }
    var bgPicker by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Slot?>(null) }
    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolBtn(st.tool == "pen", "Pen", onClick = { st.tool = "pen" }) { Icon(Icons.Filled.Edit, "Pen") }
            ToolBtn(st.tool == "marker", "Highlighter", onClick = { st.tool = "marker" }) { Icon(Icons.Filled.Brush, "Highlighter") }
            ToolBtn(st.tool == "eraser", "Eraser", onClick = { st.tool = "eraser" }) { EraserIcon() }
            Box(Modifier.width(1.dp).height(28.dp).background(Line))
            ToolBtn(false, "Undo", enabled = idea.strokes.isNotEmpty(), onClick = { st.undo() }) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo") }
            ToolBtn(false, "Redo", enabled = st.redo.isNotEmpty(), onClick = { st.redoOne() }) { Icon(Icons.AutoMirrored.Filled.Redo, "Redo") }
            ToolBtn(false, "Clear page", onClick = { if (st.clear()) toast(ctx, "Page cleared. Undo brings it back.") }) { Icon(Icons.Filled.Delete, "Clear page") }
            ToolBtn(false, "Background color", onClick = { bgPicker = true }) {
                Box(
                    Modifier.size(24.dp).clip(RoundedCornerShape(6.dp)).background(Color(paperColor(idea.paper)))
                        .border(2.dp, LocalContentColor.current, RoundedCornerShape(6.dp))
                )
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
            val w = minOf(maxWidth, maxHeight * 0.75f)
            SketchPad(st, Modifier.size(w, w / 0.75f).border(1.dp, Color(0xFF2C2932), RoundedCornerShape(6.dp)))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val dot = (st.size * .3f).coerceIn(3f, 30f)
            Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(dot.dp).clip(CircleShape).background(Color(st.color).copy(alpha = st.opacity)))
            }
            Column(Modifier.weight(1f)) {
                Text("Size ${st.size.toInt()}", color = Muted, fontSize = 11.sp)
                Slider(
                    value = st.size, onValueChange = { st.size = it }, valueRange = 1f..120f, modifier = Modifier.height(28.dp),
                    colors = SliderDefaults.colors(thumbColor = Hl, activeTrackColor = Hl, inactiveTrackColor = Line),
                )
            }
            Column(Modifier.weight(1f)) {
                Text("Opacity ${(st.opacity * 100).toInt()}%", color = Muted, fontSize = 11.sp)
                Slider(
                    value = st.opacity, onValueChange = { st.opacity = it }, valueRange = 0.05f..1f, modifier = Modifier.height(28.dp),
                    colors = SliderDefaults.colors(thumbColor = Hl, activeTrackColor = Hl, inactiveTrackColor = Line),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            val slots = remember(idea.palette.toList(), Store.pens.toList(), st.color) {
                val pens = Store.pens.mapIndexed { i, c -> Slot(c, "pen", i) }
                val pal = idea.palette.mapIndexedNotNull { i, s -> if (s.color in Store.pens) null else Slot(s.color, "palette", i) }
                    .distinctBy { it.color }
                val all = pal + pens
                if (all.any { it.color == st.color }) all else listOf(Slot(st.color, "current", -1)) + all
            }
            LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
                items(slots) { slot ->
                    val on = slot.color == st.color
                    Box(
                        Modifier.size(34.dp)
                            .border(if (on) 3.dp else 2.dp, if (on) Hl else Color(0xFF3A3640), CircleShape)
                            .padding(if (on) 4.dp else 2.dp).clip(CircleShape).background(Color(slot.color))
                            .combinedClickable(
                                onClickLabel = "Use color",
                                onLongClickLabel = "Change this color",
                                onClick = { st.color = slot.color; if (st.tool == "eraser") st.tool = "pen" },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    editing = slot
                                },
                            )
                    )
                }
                item {
                    Box(
                        Modifier.size(34.dp).clip(CircleShape)
                            .background(GBrush.sweepGradient(listOf(RedPen, Hl, Color(0xFF3AA76D), Color(0xFF3F7BE0), Color(0xFF8B5CF6), RedPen)))
                            .clickable { picker = true }
                    )
                }
            }
        }
    }
    if (picker) ColorPickerDialog(st.color, onPick = { st.color = it; if (st.tool == "eraser") st.tool = "pen"; picker = false }, onDismiss = { picker = false })
    if (bgPicker) ColorPickerDialog(
        paperColor(idea.paper), title = "Background color", presets = BG_PRESETS,
        onPick = { st.setPaper(it); bgPicker = false }, onDismiss = { bgPicker = false },
    )
    val ed = editing
    if (ed != null) ColorPickerDialog(
        ed.color, title = "Change this color",
        onPick = { c ->
            when (ed.kind) {
                "pen" -> if (ed.index in Store.pens.indices) { Store.pens[ed.index] = c; Store.savePens() }
                "palette" -> if (ed.index in idea.palette.indices) { idea.palette[ed.index] = idea.palette[ed.index].copy(color = c); idea.touch() }
            }
            st.color = c
            if (st.tool == "eraser") st.tool = "pen"
            editing = null
        },
        onDismiss = { editing = null },
    )
}

/* ------------------------------ Notes ------------------------------ */

@Composable
fun SectionLabel(t: String) = Text(t, color = Muted, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NotesTab(idea: Idea) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var dict by remember { mutableStateOf<LiveDictation?>(null) }
    var newItem by rememberSaveable { mutableStateOf("") }
    var viewing by remember { mutableStateOf<String?>(null) }

    val startDict: () -> Unit = {
        val base = if (idea.notes.isEmpty() || idea.notes.endsWith(" ") || idea.notes.endsWith("\n")) idea.notes else idea.notes + " "
        val d = LiveDictation(ctx, onText = { fin, part -> idea.notes = base + fin + part; idea.touch() }, onFail = { msg -> dict = null; toast(ctx, msg) })
        if (d.start()) dict = d
    }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startDict() else toast(ctx, "Microphone permission is needed to dictate")
    }
    DisposableEffect(Unit) { onDispose { dict?.stop() } }
    val pickPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(8)) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val names = withContext(Dispatchers.IO) { uris.mapNotNull { importPhoto(ctx, it) } }
            idea.photos.addAll(names); idea.touch()
            if (names.size < uris.size) toast(ctx, "Some photos couldn't be added")
        }
    }
    val addItem = {
        val v = newItem.trim()
        if (v.isNotEmpty()) { idea.checklist.add(CheckItem(v, false)); newItem = ""; idea.touch() }
    }

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 30.dp)) {
        SectionLabel("Medium")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            MEDIA.forEach { m ->
                FilterChip(selected = idea.medium == m, onClick = { idea.medium = if (idea.medium == m) "" else m; idea.touch() }, label = { Text(m) }, colors = chipColors())
            }
        }
        SectionLabel("The idea")
        OutlinedTextField(
            value = idea.notes, onValueChange = { idea.notes = it; idea.touch() },
            placeholder = { Text("What's the piece? Mood, light, composition, what it's about…") },
            modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp), shape = RoundedCornerShape(14.dp), colors = fieldColors(),
        )
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val on = dict != null
            Button(
                onClick = {
                    if (on) { dict?.stop(); dict = null }
                    else if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startDict()
                    else perm.launch(Manifest.permission.RECORD_AUDIO)
                },
                colors = ButtonDefaults.buttonColors(containerColor = if (on) RedPen else Panel, contentColor = if (on) Color.White else InkC),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(if (on) Icons.Filled.Stop else Icons.Filled.Mic, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (on) "Stop" else "Dictate", fontWeight = FontWeight.Bold)
            }
            if (on) Text("Listening…", color = RedPen, modifier = Modifier.padding(start = 12.dp))
        }
        Text("Speak and your words are typed into the note. Your keyboard's mic works too.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))

        SectionLabel("Checklist")
        idea.checklist.forEachIndexed { i, c ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                Box(
                    Modifier.size(26.dp).clip(CircleShape).background(if (c.done) Hl else Color.Transparent)
                        .border(2.dp, if (c.done) Hl else Color(0xFF5D5866), CircleShape)
                        .clickable { idea.checklist[i] = c.copy(done = !c.done); idea.touch() },
                    contentAlignment = Alignment.Center,
                ) { if (c.done) Icon(Icons.Filled.Check, "Done", tint = OnHl, modifier = Modifier.size(16.dp)) }
                BasicTextField(
                    value = c.text, onValueChange = { idea.checklist[i] = c.copy(text = it); idea.touch() },
                    textStyle = TextStyle(
                        color = if (c.done) Muted else InkC, fontSize = 16.sp,
                        textDecoration = if (c.done) TextDecoration.LineThrough else TextDecoration.None,
                    ),
                    cursorBrush = SolidColor(Hl), modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 10.dp),
                )
                IconButton(onClick = { idea.checklist.removeAt(i); idea.touch() }) { Icon(Icons.Filled.Close, "Remove item", tint = Muted) }
            }
            HorizontalDivider(color = Line)
        }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newItem, onValueChange = { newItem = it }, singleLine = true,
                placeholder = { Text("Add an item") }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp), colors = fieldColors(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { addItem() }),
            )
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = addItem, shape = RoundedCornerShape(12.dp), modifier = Modifier.height(52.dp)) { Text("Add", color = InkC) }
        }

        SectionLabel("Reference photos")
        val tiles = idea.photos.toList() + listOf("+")
        tiles.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                row.forEach { name ->
                    Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(Panel)) {
                        if (name == "+") {
                            Column(
                                Modifier.fillMaxSize().border(1.5.dp, Color(0xFF4A4652), RoundedCornerShape(12.dp))
                                    .clickable { pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(Icons.Filled.AddPhotoAlternate, null, tint = Muted)
                                Text("Add photo", color = Muted, fontSize = 13.sp)
                            }
                        } else {
                            FileImage(Store.photo(name), name, 400, Modifier.fillMaxSize().clickable { viewing = name })
                            IconButton(
                                onClick = { idea.photos.remove(name); idea.touch(); Store.photo(name).delete() },
                                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(28.dp).clip(CircleShape).background(Color(0x99000000)),
                            ) { Icon(Icons.Filled.Close, "Remove photo", tint = Color.White, modifier = Modifier.size(16.dp)) }
                        }
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    viewing?.let { name ->
        Dialog(onDismissRequest = { viewing = null }) {
            FileImage(Store.photo(name), name, 2000, Modifier.fillMaxWidth().clickable { viewing = null }, ContentScale.Fit)
        }
    }
}

/* ------------------------------ Voice ------------------------------ */

fun transcribeMemo(ctx: android.content.Context, idea: Idea, memoId: String) {
    FileTranscriber.run(ctx, memoId, Store.audio(memoId)) { text, err ->
        val i = idea.memos.indexOfFirst { it.id == memoId }
        if (text != null && i >= 0) {
            val m = idea.memos[i]
            idea.memos[i] = m.copy(transcript = if (m.transcript.isBlank()) text else m.transcript.trimEnd() + " " + text)
            idea.touch(); Store.save(idea)
        } else if (err != null) toast(ctx, err)
    }
}

@Composable
fun VoiceTab(idea: Idea) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var rec by remember { mutableStateOf<WavRecorder?>(null) }
    var recId by remember { mutableStateOf("") }
    var t0 by remember { mutableLongStateOf(0L) }
    var elapsed by remember { mutableLongStateOf(0L) }
    var level by remember { mutableFloatStateOf(0f) }
    var deleting by remember { mutableStateOf<Memo?>(null) }

    fun begin() {
        val id = newId()
        val r = WavRecorder(Store.audio(id))
        if (r.start()) { rec = r; recId = id; t0 = System.currentTimeMillis(); elapsed = 0 } else toast(ctx, "Couldn't start the microphone")
    }
    fun finish(r: WavRecorder, id: String, dur: Long, transcribe: Boolean) {
        if (dur < 700) { Store.audio(id).delete(); toast(ctx, "Too short to save"); return }
        if (!Store.ideas.contains(idea)) { Store.ideas.add(idea) }
        idea.memos.add(0, Memo(id, System.currentTimeMillis(), dur, ""))
        idea.touch(); Store.save(idea)
        if (transcribe) transcribeMemo(ctx, idea, id)
    }
    fun end() {
        val r = rec ?: return
        rec = null
        val id = recId
        val dur = System.currentTimeMillis() - t0
        scope.launch {
            withContext(Dispatchers.IO) { r.stop() }
            finish(r, id, dur, true)
        }
    }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) begin() else toast(ctx, "Microphone permission is needed to record")
    }
    val recNow by rememberUpdatedState(rec)
    DisposableEffect(Unit) {
        onDispose {
            // Leaving the tab mid-recording still saves the memo.
            recNow?.let { r -> r.stop(); finish(r, recId, System.currentTimeMillis() - t0, true) }
            Player.stop()
        }
    }
    LaunchedEffect(rec) {
        while (rec != null) { elapsed = System.currentTimeMillis() - t0; level = rec?.level ?: 0f; delay(80) }
        level = 0f
    }
    LaunchedEffect(Player.playingId) { while (Player.playingId != null) { Player.tick(); delay(100) } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 30.dp)) {
        Column(Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val live = rec != null
            Box(
                Modifier.size(116.dp).scale(if (live) 1f + level * .25f else 1f).clip(CircleShape).background(Panel)
                    .border(3.dp, if (live) RedPen else Line, CircleShape)
                    .clickable(onClickLabel = if (live) "Stop recording" else "Record voice memo") {
                        if (live) end()
                        else if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) begin()
                        else perm.launch(Manifest.permission.RECORD_AUDIO)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(if (live) 38.dp else 48.dp).clip(if (live) RoundedCornerShape(8.dp) else CircleShape).background(RedPen))
            }
            Text(fmtDur(elapsed), fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = InkC, modifier = Modifier.padding(top = 10.dp))
            Text(
                if (live) "Recording… tap to stop. The transcript appears when you stop." else "Tap to record. Your memo is transcribed when you stop.",
                color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp, start = 12.dp, end = 12.dp),
            )
        }
        SectionLabel("Memos")
        if (idea.memos.isEmpty()) Text("No memos yet.", color = Muted)
        idea.memos.forEachIndexed { i, m -> MemoCard(idea, i, m, onDelete = { deleting = m }) }
    }

    deleting?.let { m ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this memo?") },
            confirmButton = {
                TextButton(onClick = {
                    if (Player.playingId == m.id) Player.stop()
                    idea.memos.removeAll { it.id == m.id }; Store.audio(m.id).delete(); idea.touch(); deleting = null
                }) { Text("Delete", color = Color(0xFFFF7A66)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
fun MemoCard(idea: Idea, index: Int, m: Memo, onDelete: () -> Unit) {
    val ctx = LocalContext.current
    val shape = RoundedCornerShape(16.dp)
    val playing = Player.playingId == m.id
    val busy = m.id in FileTranscriber.busy
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(shape).background(Panel).border(1.dp, Line, shape).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = { Player.toggle(m.id, Store.audio(m.id)) },
                modifier = Modifier.size(44.dp).clip(CircleShape).background(if (playing) Hl else Color(0xFF26232C)),
            ) { Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Pause" else "Play", tint = if (playing) OnHl else InkC) }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Row {
                    Text(fmtDate(ctx, m.created), color = Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text(fmtDur(m.durMs), color = Muted, fontSize = 13.sp)
                }
                LinearProgressIndicator(
                    progress = { if (playing) Player.pos.toFloat() / Player.dur else 0f },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = Hl, trackColor = Line,
                )
            }
        }
        OutlinedTextField(
            value = m.transcript,
            onValueChange = { v -> val i = idea.memos.indexOfFirst { it.id == m.id }; if (i >= 0) { idea.memos[i] = idea.memos[i].copy(transcript = v); idea.touch() } },
            placeholder = { Text(if (busy) "Transcribing…" else "Transcript (type, or tap Transcribe)") },
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 70.dp), shape = RoundedCornerShape(12.dp), colors = fieldColors(),
        )
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { transcribeMemo(ctx, idea, m.id) }, enabled = !busy) { Text(if (busy) "Transcribing…" else "Transcribe", color = if (busy) Muted else Hl) }
            TextButton(onClick = {
                if (m.transcript.isBlank()) toast(ctx, "No transcript to add yet") else {
                    idea.notes = (if (idea.notes.isBlank()) "" else idea.notes.trimEnd() + "\n\n") + m.transcript.trim()
                    idea.touch(); toast(ctx, "Added to notes")
                }
            }) { Text("Add to notes", color = InkC) }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDelete) { Text("Delete", color = Color(0xFFFF7A66)) }
        }
    }
}

/* ------------------------------ Colors ------------------------------ */

private val SUGGEST = listOf(0xFF5B3A8C, 0xFFA8D8FF, 0xFFEFE4CF, 0xFF7A1F2B, 0xFFF5C542).map { it.toInt() }

@Composable
fun ColorsTab(idea: Idea) {
    var editing by remember { mutableStateOf<Int?>(null) }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(Modifier.fillMaxWidth().height(72.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, Line, RoundedCornerShape(16.dp))) {
            if (idea.palette.isEmpty()) Box(Modifier.fillMaxSize().background(Panel), contentAlignment = Alignment.Center) { Text("No colors yet", color = Muted) }
            idea.palette.forEach { Box(Modifier.weight(1f).fillMaxHeight().background(Color(it.color))) }
        }
        Spacer(Modifier.height(10.dp))
        idea.palette.forEachIndexed { i, s ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(Color(s.color)).border(1.dp, Color(0xFF3A3640), RoundedCornerShape(14.dp)).clickable { editing = i })
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    BasicTextField(
                        value = s.label, onValueChange = { idea.palette[i] = s.copy(label = it); idea.touch() },
                        textStyle = TextStyle(color = InkC, fontSize = 16.sp), cursorBrush = SolidColor(Hl),
                        decorationBox = { inner -> Box { if (s.label.isEmpty()) Text("Name this color", color = Color(0xFF6A6573), fontSize = 16.sp); inner() } },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    )
                    Text(hex(s.color), color = Muted, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                }
                IconButton(onClick = { idea.palette.removeAt(i); idea.touch() }) { Icon(Icons.Filled.Close, "Remove color", tint = Muted) }
            }
            HorizontalDivider(color = Line)
        }
        Button(
            onClick = { idea.palette.add(Swatch(SUGGEST[idea.palette.size % SUGGEST.size], "")); idea.touch(); editing = idea.palette.lastIndex },
            colors = ButtonDefaults.buttonColors(containerColor = Hl, contentColor = OnHl), shape = RoundedCornerShape(12.dp),
            modifier = Modifier.padding(top = 14.dp),
        ) { Icon(Icons.Filled.Add, null); Spacer(Modifier.width(6.dp)); Text("Add color", fontWeight = FontWeight.Bold) }
        Text(
            "Name each color the way you think of it, like \"deep red wine with window glints.\" Palette colors also show up as sketch colors.",
            color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp),
        )
    }
    val ei = editing
    if (ei != null && ei in idea.palette.indices) {
        ColorPickerDialog(
            idea.palette[ei].color,
            onPick = { idea.palette[ei] = idea.palette[ei].copy(color = it); idea.touch(); editing = null },
            onDismiss = { editing = null },
        )
    }
}

fun hex(c: Int) = String.format("#%06X", c and 0xFFFFFF)

@Composable
fun ColorPickerDialog(
    initial: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
    title: String = "Pick a color",
    presets: List<Int> = emptyList(),
) {
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(initial, it) } }
    var h by remember { mutableFloatStateOf(hsv[0]) }
    var s by remember { mutableFloatStateOf(hsv[1]) }
    var v by remember { mutableFloatStateOf(hsv[2]) }
    val color = android.graphics.Color.HSVToColor(floatArrayOf(h, s, v))
    var hexText by remember(color) { mutableStateOf(hex(color)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (presets.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
                        items(presets) { p ->
                            Box(
                                Modifier.size(32.dp).clip(CircleShape).background(Color(p))
                                    .border(2.dp, if (p == color) Hl else Color(0xFF3A3640), CircleShape)
                                    .clickable {
                                        val out = FloatArray(3); android.graphics.Color.colorToHSV(p, out); h = out[0]; s = out[1]; v = out[2]
                                    }
                            )
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(14.dp)).background(Color(color)))
                PickerSlider("Hue", h, 0f..360f, GBrush.horizontalGradient((0..6).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f))) })) { h = it }
                PickerSlider("Saturation", s, 0f..1f, GBrush.horizontalGradient(listOf(Color(android.graphics.Color.HSVToColor(floatArrayOf(h, 0f, v))), Color(android.graphics.Color.HSVToColor(floatArrayOf(h, 1f, v)))))) { s = it }
                PickerSlider("Brightness", v, 0f..1f, GBrush.horizontalGradient(listOf(Color.Black, Color(android.graphics.Color.HSVToColor(floatArrayOf(h, s, 1f)))))) { v = it }
                OutlinedTextField(
                    value = hexText, singleLine = true, label = { Text("Hex") }, colors = fieldColors(),
                    onValueChange = { t ->
                        hexText = t
                        runCatching { android.graphics.Color.parseColor(if (t.startsWith("#")) t else "#$t") }.getOrNull()?.let { c ->
                            if (t.trimStart('#').length == 6) {
                                val out = FloatArray(3); android.graphics.Color.colorToHSV(c, out); h = out[0]; s = out[1]; v = out[2]
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onPick(Color(color).toArgb()) }) { Text("Use color", color = Hl) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PickerSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, track: GBrush, onChange: (Float) -> Unit) {
    Text(label, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp))
    Box(Modifier.fillMaxWidth().padding(top = 6.dp).height(10.dp).clip(RoundedCornerShape(5.dp)).background(track))
    Slider(
        value = value, onValueChange = onChange, valueRange = range,
        colors = SliderDefaults.colors(thumbColor = InkC, activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent),
    )
}
