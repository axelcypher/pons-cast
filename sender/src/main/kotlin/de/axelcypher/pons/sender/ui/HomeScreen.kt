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
import de.axelcypher.pons.protocol.SharedBookmark
import de.axelcypher.pons.sender.store.Bookmark

/**
 * Startseite mit großen Kacheln: oben die gemeinsamen Lesezeichen vom Fernseher ([shared], werden
 * dort gepflegt), darunter die eigenen ([bookmarks]; langes Drücken zum Umbenennen oder Löschen).
 * Eigene Lesezeichen, die es auch vom Fernseher gibt, erscheinen nur einmal.
 */
@Composable
fun HomeScreen(
    bookmarks: List<Bookmark>,
    onOpen: (String) -> Unit,
    onRename: (Bookmark, String) -> Unit,
    onDelete: (Bookmark) -> Unit,
    shared: List<SharedBookmark> = emptyList(),
    /** Noch kein Fernseher gekoppelt: großen Knopf zum Verbinden zeigen. */
    needsTv: Boolean = false,
    onTv: () -> Unit = {},
) {
    var editing by remember { mutableStateOf<Bookmark?>(null) }
    var explaining by remember { mutableStateOf<SharedBookmark?>(null) }
    val own = remember(bookmarks, shared) { ownWithoutShared(bookmarks, shared) }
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
                    homeHint(hasShared = shared.isNotEmpty(), hasOwn = own.isNotEmpty()),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (shared.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("Vom Fernseher") }
            items(shared, key = { "tv:" + it.id }) { bookmark ->
                BookmarkTile(bookmark.title, onClick = { onOpen(bookmark.url) }, onLongClick = { explaining = bookmark })
            }
            if (own.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("Eigene Lesezeichen") }
            }
        }
        items(own, key = { "own:" + it.url }) { bookmark ->
            BookmarkTile(bookmark.title, onClick = { onOpen(bookmark.url) }, onLongClick = { editing = bookmark })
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
    explaining?.let { sharedBookmark ->
        // Ein eigenes Lesezeichen mit derselben Adresse ist ausgeblendet; hier bleibt es löschbar.
        val ownCopy = bookmarks.firstOrNull { it.url == sharedBookmark.url }
        AlertDialog(
            onDismissRequest = { explaining = null },
            title = { Text("Lesezeichen vom Fernseher") },
            text = {
                Text(
                    "Diese Lesezeichen kommen vom Fernseher und erscheinen auf allen verbundenen Geräten. " +
                        "Geändert werden sie am Fernseher." +
                        if (ownCopy != null) " Diese Seite ist zusätzlich als eigenes Lesezeichen gemerkt." else "",
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            confirmButton = { FlatButton("OK", { explaining = null }) },
            dismissButton = ownCopy?.let { own ->
                { FlatButton("Eigenes löschen", { onDelete(own); explaining = null }) }
            },
        )
    }
}

/** Eigene Lesezeichen ohne die, deren Adresse schon in der Gruppe „Vom Fernseher“ steht. */
internal fun ownWithoutShared(bookmarks: List<Bookmark>, shared: List<SharedBookmark>): List<Bookmark> {
    val sharedUrls = shared.mapTo(HashSet()) { it.url }
    return bookmarks.filterNot { it.url in sharedUrls }
}

/** Hinweis unter „Startseite“, passend zu dem, was darunter steht. */
internal fun homeHint(hasShared: Boolean, hasOwn: Boolean): String =
    when {
        !hasShared && !hasOwn -> "Oben eine Adresse oder ein Suchwort eingeben. Mit dem Stern wird eine Seite hier gemerkt."
        hasOwn -> "Antippen zum Öffnen. Eigene Lesezeichen lange drücken zum Umbenennen oder Löschen."
        else -> "Antippen zum Öffnen. Mit dem Stern lassen sich eigene Seiten dazu merken."
    }

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookmarkTile(title: String, onClick: () -> Unit, onLongClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(112.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.CenterStart) {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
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
