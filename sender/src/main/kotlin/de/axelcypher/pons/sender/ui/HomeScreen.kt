package de.axelcypher.pons.sender.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.axelcypher.pons.protocol.SharedBookmark
import de.axelcypher.pons.sender.PonsColors
import de.axelcypher.pons.sender.PonsDimens
import de.axelcypher.pons.sender.PonsType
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
        columns = GridCells.Adaptive(minSize = PonsDimens.TileMinWidth),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = PonsDimens.PageMargin, end = PonsDimens.PageMargin, top = 8.dp, bottom = PonsDimens.PageMargin),
        horizontalArrangement = Arrangement.spacedBy(PonsDimens.Gap),
        verticalArrangement = Arrangement.spacedBy(PonsDimens.Gap),
    ) {
        if (needsTv) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Panel(highlight = true) {
                    CardTitle("Noch kein Fernseher verbunden")
                    PonsButton("Fernseher verbinden", onTv, Modifier.fillMaxWidth(), kind = ButtonKind.PRIMARY, icon = PonsIcons.Tv)
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                PageTitle("Startseite")
                SubText(homeHint(hasShared = shared.isNotEmpty(), hasOwn = own.isNotEmpty()), Modifier.padding(top = 2.dp))
            }
        }
        if (shared.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { SectionHeader("Vom Fernseher", PonsIcons.Tv) }
            items(shared, key = { "tv:" + it.id }) { bookmark ->
                BookmarkTile(bookmark.title, onClick = { onOpen(bookmark.url) }, onLongClick = { explaining = bookmark })
            }
            if (own.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { SectionHeader("Eigene Lesezeichen", PonsIcons.Star) }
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
        PonsDialog(
            onDismiss = { explaining = null },
            title = "Lesezeichen vom Fernseher",
            buttons = {
                ownCopy?.let { own -> DialogButton("Eigenes löschen") { onDelete(own); explaining = null } }
                DialogButton("OK") { explaining = null }
            },
        ) {
            Text(
                "Diese Lesezeichen kommen vom Fernseher und erscheinen auf allen verbundenen Geräten. " +
                    "Geändert werden sie am Fernseher." +
                    if (ownCopy != null) " Diese Seite ist zusätzlich als eigenes Lesezeichen gemerkt." else "",
                style = PonsType.Body,
            )
        }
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

/** Kachel 72 hoch, Ecken 16, Fläche 8 % mit Rand 10 %. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookmarkTile(title: String, onClick: () -> Unit, onLongClick: () -> Unit) {
    val shape = RoundedCornerShape(PonsDimens.CardCorner)
    Box(
        Modifier
            .fillMaxWidth()
            .height(PonsDimens.Tile)
            .clip(shape)
            .background(PonsColors.Surface8)
            .border(1.dp, PonsColors.Line, shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(title, style = PonsType.Body.copy(fontWeight = FontWeight.Medium, lineHeight = 19.5.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Lesezeichen umbenennen oder löschen. */
@Composable
fun BookmarkDialog(bookmark: Bookmark, onDismiss: () -> Unit, onRename: (String) -> Unit, onDelete: () -> Unit) {
    var title by remember(bookmark) { mutableStateOf(bookmark.title) }
    PonsDialog(
        onDismiss = onDismiss,
        title = "Lesezeichen",
        buttons = {
            DialogButton("Löschen", onDelete)
            DialogButton("Speichern") { onRename(title) }
        },
    ) {
        LabeledField("Name", title, { title = it.take(60) })
    }
}

/** Eingabefeld 48 hoch mit Beschriftung innen; Rand 14 %, im Fokus 2 dp weiß. */
@Composable
private fun LabeledField(label: String, value: String, onValueChange: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(PonsDimens.ControlCorner)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = PonsType.Body.copy(color = PonsColors.Text, fontSize = 16.sp),
        cursorBrush = SolidColor(PonsColors.Text),
        modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        decorationBox = { inner ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = PonsDimens.FieldWithLabel)
                    .clip(shape)
                    .background(PonsColors.Surface8)
                    .border(if (focused) 2.dp else 1.dp, if (focused) PonsColors.Text else PonsColors.FieldLine, shape)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(label, style = PonsType.Section.copy(fontWeight = FontWeight.Medium), color = PonsColors.Muted)
                inner()
            }
        },
    )
}
