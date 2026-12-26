@file:OptIn(ExperimentalFoundationApi::class)

package com.moderncast.remote

import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class Entry(val uri: Uri, val name: String)

private fun load(context: Context, type: String): List<Entry> {
    val table = when (type) {
        "photo" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        "audio" -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        else -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    }
    val found = ArrayList<Entry>()
    runCatching {
        context.contentResolver.query(table, arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME),
            null, null, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
            while (c.moveToNext()) found.add(Entry(ContentUris.withAppendedId(table, c.getLong(0)), c.getString(1) ?: "File"))
        }
    }
    return found
}

/** The phone's own videos, photos and music, newest first. Tap to play, hold to add to the queue. */
@Composable
fun Library(type: String, allowed: Int, controller: CastController, actions: Actions, close: () -> Unit) {
    val context = LocalContext.current
    val permitted = remember(type, allowed) {
        context.checkSelfPermission(libraryPermission(type)) == PackageManager.PERMISSION_GRANTED
    }
    var all by remember(type) { mutableStateOf<List<Entry>?>(null) }
    var search by remember(type) { mutableStateOf("") }
    var byName by remember(type) { mutableStateOf(false) }
    LaunchedEffect(type, permitted) {
        if (permitted) all = withContext(Dispatchers.IO) { load(context, type) } else actions.allowLibrary(type)
    }
    val shown = remember(all, search, byName) {
        val list = all.orEmpty().filter { it.name.contains(search, ignoreCase = true) }
        if (byName) list.sortedBy { it.name.lowercase() } else list
    }
    fun play(from: Int) {
        controller.add(shown.drop(from).take(200).map { it.uri }, type, replace = true)
        close()
    }
    fun queue(entry: Entry) {
        controller.add(listOf(entry.uri), type, playNow = false)
        Toast.makeText(context, "Added to the queue", Toast.LENGTH_SHORT).show()
    }
    val title = when (type) { "photo" -> "Photos"; "audio" -> "Music"; else -> "Videos" }

    Column(Modifier.fillMaxSize().background(Color(0xFF101118)).pointerInput(Unit) { detectTapGestures {} }.padding(horizontal = 16.dp)) {
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(close) { Icon(Icons.Rounded.ArrowBack, "Back") }
            Text(title, Modifier.weight(1f).padding(start = 4.dp), fontSize = 24.sp, fontWeight = FontWeight.Bold)
            TextButton({ actions.pick(type); close() }) { Text("Files") }
        }
        OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true,
            shape = RoundedCornerShape(28.dp), placeholder = { Text("Search") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) })
        Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!byName, { byName = false }, { Text("Newest") })
            FilterChip(byName, { byName = true }, { Text("Name") })
        }
        when {
            !permitted -> Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                Text("Allow access to show your ${title.lowercase()} here")
                Button({ actions.allowLibrary(type) }, Modifier.padding(16.dp)) { Text("Allow") }
                TextButton({ actions.pick(type); close() }) { Text("Choose files instead") }
            }
            all == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
            shown.isEmpty() -> Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Nothing found") }
            else -> LazyVerticalGrid(GridCells.Adaptive(if (type == "audio") 320.dp else 108.dp), Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("${shown.size} items · hold one to queue it", color = Color(0xFFB4B6C8), fontSize = 13.sp)
                }
                items(shown, key = { it.uri.toString() }) { entry ->
                    val tap = Modifier.combinedClickable(onClick = { play(shown.indexOf(entry)) }, onLongClick = { queue(entry) })
                    if (type == "audio") ListItem({ Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        tap.clip(RoundedCornerShape(16.dp)), leadingContent = { Icon(Icons.Rounded.MusicNote, null) })
                    else Box(tap.aspectRatio(1f).clip(RoundedCornerShape(16.dp)).background(Color(0xFF1C1C2C))) {
                        val request = remember(entry.uri) {
                            ImageRequest.Builder(context).data(entry.uri).size(360).apply {
                                if (type == "video") decoderFactory(VideoFrameDecoder.Factory())
                            }.crossfade(true).build()
                        }
                        AsyncImage(request, entry.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        if (type == "video") Text(entry.name, Modifier.align(Alignment.BottomStart).fillMaxWidth()
                            .background(Color.Black.copy(alpha = .6f)).padding(horizontal = 8.dp, vertical = 3.dp),
                            fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
