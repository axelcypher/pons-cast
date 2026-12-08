package de.axelcypher.pons.sender.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.axelcypher.pons.sender.store.Bookmark

/** Startseite mit großen Kacheln für die Lesezeichen; langes Drücken zum Umbenennen oder Löschen. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    bookmarks: List<Bookmark>,
    onOpen: (String) -> Unit,
    onRename: (Bookmark, String) -> Unit,
    onDelete: (Bookmark) -> Unit,
    /** Noch kein Fernseher gekoppelt: großen Knopf zum Verbinden zeigen. */
    needsTv: Boolean = false,
    onTv: () -> Unit = {},
) {
    var editing by remember { mutableStateOf<Bookmark?>(null) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 170.dp),
        modifier = Modifier.fillMaxSize().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (needsTv) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Panel(highlight = true) {
                    Text("Noch kein Fernseher verbunden", style = MaterialTheme.typography.titleLarge)
                    BigButton("Fernseher verbinden", onTv, Modifier.fillMaxWidth().padding(top = 12.dp))
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.padding(bottom = 8.dp)) {
                Text("Startseite", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                Text(
                    if (bookmarks.isEmpty()) {
                        "Oben eine Adresse oder ein Suchwort eingeben. Mit dem Stern wird eine Seite hier gemerkt."
                    } else {
                        "Antippen zum Öffnen. Lange drücken zum Umbenennen oder Löschen."
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(bookmarks, key = { it.url }) { bookmark ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(112.dp)
                    .combinedClickable(onClick = { onOpen(bookmark.url) }, onLongClick = { editing = bookmark }),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.CenterStart) {
                    Text(bookmark.title, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    editing?.let { bookmark ->
        BookmarkDialog(
            bookmark = bookmark,
            onDismiss = { editing = null },
            onRename = { title -> onRename(bookmark, title); editing = null },
            onDelete = { onDelete(bookmark); editing = null },
        )
    }
}

/** Lesezeichen umbenennen oder löschen. */
@Composable
fun BookmarkDialog(bookmark: Bookmark, onDismiss: () -> Unit, onRename: (String) -> Unit, onDelete: () -> Unit) {
    var title by remember(bookmark) { mutableStateOf(bookmark.title) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Lesezeichen") },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it.take(60) },
                label = { Text("Name") },
                singleLine = true,
                textStyle = MaterialTheme.typography.titleLarge,
            )
        },
        confirmButton = { FlatButton("Speichern", { onRename(title) }) },
        dismissButton = { FlatButton("Löschen", onDelete) },
    )
}
