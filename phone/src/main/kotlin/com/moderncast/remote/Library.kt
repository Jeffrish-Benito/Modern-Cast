package com.moderncast.remote

import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import java.io.File

private class Entry(val uri: Uri, val name: String, val folder: String)

@Suppress("DEPRECATION")
private fun load(context: Context, type: String): List<Entry> {
    val table = when (type) {
        "photo" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        "audio" -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        else -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    }
    val found = ArrayList<Entry>()
    runCatching {
        context.contentResolver.query(table, arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.DATA), null, null, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
            while (c.moveToNext()) {
                val folder = c.getString(2)?.let { File(it).parentFile?.name } ?: "Other"
                found.add(Entry(ContentUris.withAppendedId(table, c.getLong(0)), c.getString(1) ?: "File", folder))
            }
        }
    }
    return found
}

/** Folders across the top. Tap plays on from there; hold picks files for your own list. */
@Composable
fun Library(type: String, allowed: Int, controller: CastController, actions: Actions, close: () -> Unit) {
    val context = LocalContext.current
    val permitted = remember(type, allowed) {
        context.checkSelfPermission(libraryPermission(type)) == PackageManager.PERMISSION_GRANTED
    }
    var all by remember(type) { mutableStateOf<List<Entry>?>(null) }
    var folder by remember(type) { mutableStateOf<String?>(null) }
    var search by remember(type) { mutableStateOf("") }
    var byName by remember(type) { mutableStateOf(type == "audio") }
    var picked by remember(type) { mutableStateOf<List<Entry>>(emptyList()) }
    LaunchedEffect(type, permitted) {
        if (permitted) all = withContext(Dispatchers.IO) { load(context, type) } else actions.allowLibrary(type)
    }
    val folders = remember(all) { all.orEmpty().map { it.folder }.distinct() }
    val shown = remember(all, folder, search, byName) {
        val list = all.orEmpty().filter { (folder == null || it.folder == folder) && it.name.contains(search, ignoreCase = true) }
        if (byName) list.sortedBy { it.name.lowercase() } else list
    }
    fun media(list: List<Entry>) = list.map { Media(it.uri, it.name, type) }
    fun play(list: List<Entry>, at: Int) {
        controller.cast(media(list), at)
        close()
    }
    fun choose(entry: Entry) { picked = if (entry in picked) picked - entry else picked + entry }
    val title = when (type) { "photo" -> "Photos"; "audio" -> "Music"; else -> "Videos" }
    BackHandler(picked.isNotEmpty()) { picked = emptyList() }

    Column(Modifier.fillMaxSize().background(Night).solidToTouch().safeDrawingPadding()) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Orb(Icons.Rounded.ArrowBack, "Back", 44.dp, onClick = close)
            Text(title, Modifier.weight(1f).padding(start = 14.dp), fontFamily = Display, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Pill(if (byName) "A to Z" else "Newest") { byName = !byName }
            Spacer(Modifier.width(8.dp))
            Pill("Files") { actions.pick(type); close() }
        }
        OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth().padding(horizontal = 14.dp), singleLine = true,
            shape = RoundedCornerShape(50), placeholder = { Text("Search") }, leadingIcon = { Icon(Icons.Rounded.Search, null) })
        LazyRow(Modifier.padding(vertical = 10.dp), contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Pill("Everything", folder == null) { folder = null } }
            items(folders) { name -> Pill(name, folder == name) { folder = name } }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (!permitted) Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                Text("Allow access to show your ${title.lowercase()} here")
                Spacer(Modifier.height(14.dp))
                Pill("Allow", true) { actions.allowLibrary(type) }
            } else if (all == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
            else if (shown.isEmpty()) Text("Nothing found", Modifier.align(Alignment.Center), color = Soft)
            else LazyVerticalGrid(GridCells.Fixed(if (type == "audio") 1 else 3), Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                itemsIndexed(shown) { i, entry ->
                    val selected = entry in picked
                    val number = picked.indexOf(entry) + 1
                    val press = Modifier.water(RoundedCornerShape(if (type == "audio") 20.dp else 4.dp), { choose(entry) }) {
                        if (picked.isEmpty()) play(shown, i) else choose(entry)
                    }
                    if (type == "audio") Row(Modifier.padding(horizontal = 12.dp, vertical = 2.dp).then(press).fillMaxWidth()
                        .background(if (selected) Glow else Mist).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.MusicNote, null)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(entry.folder, color = Soft, fontSize = 12.sp, maxLines = 1)
                        }
                        if (selected) Text("$number")
                    } else Box(press.aspectRatio(1f).background(Mist)) {
                        val request = remember(entry.uri) {
                            ImageRequest.Builder(context).data(entry.uri).size(320).apply {
                                if (type == "video") decoderFactory(VideoFrameDecoder.Factory())
                            }.crossfade(true).build()
                        }
                        AsyncImage(request, entry.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        if (type == "video") Text(entry.name, Modifier.align(Alignment.BottomStart).fillMaxWidth()
                            .background(Color(0xB316052F)).padding(horizontal = 6.dp, vertical = 2.dp),
                            fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (selected) Box(Modifier.padding(6.dp).size(28.dp).clip(CircleShape).background(Glow), Alignment.Center) {
                            Text("$number", fontSize = 13.sp)
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            if (picked.isEmpty()) Text("Hold to pick your own playlist", color = Soft, fontSize = 13.sp)
            else {
                Pill("Play ${picked.size}", true) { play(picked, 0) }
                Pill("Add to queue") { controller.enqueue(media(picked)); picked = emptyList() }
                Pill("Cancel") { picked = emptyList() }
            }
        }
    }
}
