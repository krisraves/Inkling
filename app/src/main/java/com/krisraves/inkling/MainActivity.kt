package com.krisraves.inkling

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FabPosition
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val Bg = Color(0xFF0C0B0E)
val Panel = Color(0xFF18161C)
val Line = Color(0xFF2A2730)
val InkC = Color(0xFFF3EFE6)
val Muted = Color(0xFF9C96A6)
val Hl = Color(0xFFF5C542)
val RedPen = Color(0xFFE8442E)
val OnHl = Color(0xFF1A1405)

@Composable
fun InklingTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Hl, onPrimary = OnHl, secondary = RedPen,
            background = Bg, surface = Bg, onBackground = InkC, onSurface = InkC,
            surfaceVariant = Panel, onSurfaceVariant = Muted, outline = Line,
            surfaceContainer = Color(0xFF121015), surfaceContainerHigh = Color(0xFF1B1920),
            surfaceContainerLow = Panel, error = RedPen,
        ),
        content = content,
    )
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Store.init(filesDir)
        setContent { InklingTheme { App() } }
    }
}

@Composable
fun App() {
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    val idea = openId?.let { id -> Store.ideas.firstOrNull { it.id == id } }
    if (idea == null) {
        Home(
            onOpen = { openId = it.id },
            onNew = {
                val i = Idea(newId(), System.currentTimeMillis())
                Store.ideas.add(i)
                openId = i.id
            },
        )
    } else {
        Editor(idea, onClose = { openId = null }, onOpen = { openId = it.id })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Home(onOpen: (Idea) -> Unit, onNew: () -> Unit) {
    val ctx = LocalContext.current
    var q by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("All") }
    var settings by remember { mutableStateOf(false) }
    val used = listOf("All") + MEDIA.filter { m -> Store.ideas.any { it.medium == m } }
    if (filter !in used) filter = "All"
    val query = q.trim().lowercase()
    val list = Store.ideas
        .filter { filter == "All" || it.medium == filter }
        .filter { query.isEmpty() || it.searchText().contains(query) }
        .sortedByDescending { it.updated }

    Scaffold(
        containerColor = Bg,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNew, containerColor = Hl, contentColor = OnHl, shape = RoundedCornerShape(29.dp),
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("New idea", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp) },
            )
        },
        floatingActionButtonPosition = FabPosition.Center,
    ) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp, bottom = 12.dp)) {
                Text(
                    "Inkling", fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, color = InkC,
                    modifier = Modifier.weight(1f).wrapContentWidth(Alignment.Start).drawBehind {
                        drawRect(Hl.copy(alpha = .55f), Offset(-6f, size.height * .55f), Size(size.width + 12f, size.height * .3f))
                    },
                )
                IconButton(onClick = { settings = true }, modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Panel)) {
                    Icon(Icons.Filled.Settings, "Backup and settings", tint = InkC)
                }
            }
            OutlinedTextField(
                value = q, onValueChange = { q = it }, singleLine = true,
                placeholder = { Text("Search ideas, notes, memos…") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
                colors = fieldColors(),
            )
            if (used.size > 1) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 10.dp)) {
                    items(used) { m ->
                        FilterChip(selected = filter == m, onClick = { filter = m }, label = { Text(m) }, colors = chipColors())
                    }
                }
            } else Spacer(Modifier.height(14.dp))

            when {
                Store.ideas.isEmpty() -> EmptyState("Your idea jar is empty", "Tap New idea to sketch, jot, or talk one out.")
                list.isEmpty() -> EmptyState("Nothing matches", "Try a different word or filter.")
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(150.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 110.dp),
                ) {
                    items(list, key = { it.id }) { idea -> IdeaCard(idea) { onOpen(idea) } }
                }
            }
        }
    }
    if (settings) SettingsSheet { settings = false }
}

@Composable
fun EmptyState(title: String, body: String) {
    Column(Modifier.fillMaxWidth().padding(top = 70.dp, start = 20.dp, end = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = InkC)
        Text(body, color = Muted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
fun IdeaCard(idea: Idea, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val shape = RoundedCornerShape(18.dp)
    Column(Modifier.clip(shape).background(Panel).border(1.dp, Line, shape).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).background(Color(0xFF111014))) {
            if (idea.hasSketch()) {
                FileImage(Store.thumb(idea.id), idea.thumbRev, 400, Modifier.fillMaxSize())
            } else {
                Column(Modifier.fillMaxSize()) {
                    if (idea.palette.isNotEmpty()) Row(Modifier.fillMaxWidth().fillMaxHeight(.4f)) {
                        idea.palette.forEach { Box(Modifier.weight(1f).fillMaxHeight().background(Color(it.color))) }
                    }
                    Text(
                        idea.notes.ifBlank { idea.memos.firstOrNull()?.transcript ?: "" }.ifBlank { "Empty idea" },
                        color = Muted, fontSize = 13.sp, maxLines = 7, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                idea.title.ifBlank { "Untitled idea" }, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = InkC,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                val memo = if (idea.memos.isNotEmpty()) " · ${idea.memos.size} memo${if (idea.memos.size > 1) "s" else ""}" else ""
                Text(fmtDate(ctx, idea.updated) + memo, color = Muted, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f))
                idea.palette.take(5).forEachIndexed { i, s ->
                    Box(
                        Modifier.offset(x = (-3 * i).dp).size(12.dp).clip(CircleShape).background(Color(s.color))
                            .border(1.5.dp, Panel, CircleShape)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openOutputStream(uri)?.use { exportBackup(it) } != null }.getOrDefault(false)
            }
            toast(ctx, if (ok) "Backup saved" else "Backup failed")
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val n = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openInputStream(uri)?.use { importBackup(it) } ?: -1 }.getOrDefault(-1)
            }
            if (n < 0) toast(ctx, "That file isn't an Inkling backup") else {
                Store.load(); toast(ctx, "Imported $n idea${if (n == 1) "" else "s"}"); onDismiss()
            }
        }
    }
    val usedMb = remember { Store.usageBytes() / 1048576.0 }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF1B1920)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 30.dp)) {
            Text("Backup and info", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(
                "Everything stays on this phone. Export a backup now and then so you never lose ideas, " +
                    "or to move them to a new phone.",
                color = Muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp),
            )
            Button(
                onClick = {
                    val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                    exporter.launch("inkling-backup-$stamp.zip")
                },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Hl, contentColor = OnHl),
            ) { Text("Export backup", fontWeight = FontWeight.Bold) }
            OutlinedButton(
                onClick = { importer.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                modifier = Modifier.fillMaxWidth().height(48.dp).padding(top = 0.dp),
            ) { Text("Import backup", color = InkC) }
            Text(String.format(Locale.US, "Using about %.1f MB", usedMb), color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            Text("About transcription", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp))
            Text(
                "Voice memos and dictation use your phone's built-in speech recognition, the same engine as " +
                    "keyboard dictation. Inkling tries the on-device version first. No AI chatbot or outside AI " +
                    "service is involved. Transcripts are always editable.",
                color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Hl, unfocusedBorderColor = Line, focusedContainerColor = Panel, unfocusedContainerColor = Panel,
    cursorColor = Hl, focusedTextColor = InkC, unfocusedTextColor = InkC,
    focusedPlaceholderColor = Color(0xFF6A6573), unfocusedPlaceholderColor = Color(0xFF6A6573),
)

@Composable
fun chipColors() = FilterChipDefaults.filterChipColors(
    containerColor = Panel, labelColor = Muted, selectedContainerColor = Hl, selectedLabelColor = OnHl,
)
