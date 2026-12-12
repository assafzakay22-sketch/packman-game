package com.example.screenshotorganizer

import android.Manifest
import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.IntentSender
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import coil.compose.AsyncImage
import com.example.screenshotorganizer.data.Classifier
import com.example.screenshotorganizer.data.DuplicateHash
import com.example.screenshotorganizer.data.Screenshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val model: OrganizerViewModel by viewModels()
    private var pending = emptyList<Screenshot>()
    private var operation = ""
    private var position = 0
    private var permissionVersion by mutableIntStateOf(0)
    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        permissionVersion++
        if (model.repository.hasReadPermission()) model.scan()
    }
    private val consent = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            if (Build.VERSION.SDK_INT >= 30 && operation == "delete") {
                lifecycleScope.launch {
                    pending.forEach { model.repository.forget(it.uri) }
                    finishOperation("Deleted ${pending.size} screenshots")
                }
            } else {
                continueOperation()
            }
        } else finishOperation("Permission denied; no further changes made")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                val items by model.screenshots.collectAsState()
                val status by model.status.collectAsState()
                @Suppress("UNUSED_VARIABLE") val refresh = permissionVersion
                if (!model.repository.hasReadPermission()) {
                    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
                        Text("Organize your screenshots", style = MaterialTheme.typography.headlineMedium)
                        Spacer(Modifier.height(16.dp))
                        Text("Allow access to images so screenshots can be scanned, searched and organized on this device. Your images and extracted text stay on your device.")
                        Button(onClick = { requestImagePermission() }) { Text("Allow image access") }
                        Text("If permission was denied, enable it in Android app settings.")
                    }
                } else {
                    OrganizerScreen(items, status, model,
                        onMove = { startOperation("move", it) },
                        onDelete = { startOperation("delete", it) })
                }
            }
        }
    }

    private fun requestImagePermission() {
        val permissions = if (Build.VERSION.SDK_INT >= 34) arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        else if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
        else if (Build.VERSION.SDK_INT <= 28) arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        permission.launch(permissions)
    }

    private fun startOperation(kind: String, items: List<Screenshot>) {
        if (items.isEmpty() || pending.isNotEmpty()) return
        if (Build.VERSION.SDK_INT <= 28 && ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestImagePermission()
            model.message("Allow storage write access, then try again.")
            return
        }
        pending = items.take(2000)
        operation = kind
        position = 0
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val uris = pending.map { Uri.parse(it.uri) }
                val request = if (kind == "delete") MediaStore.createDeleteRequest(contentResolver, uris)
                else MediaStore.createWriteRequest(contentResolver, uris)
                launchConsent(request.intentSender)
            } catch (e: Exception) {
                finishOperation("Could not request permission: ${e.localizedMessage}")
            }
        } else continueOperation()
    }

    private fun launchConsent(sender: IntentSender) {
        consent.launch(IntentSenderRequest.Builder(sender).build())
    }

    private fun continueOperation() {
        lifecycleScope.launch {
            while (position < pending.size) {
                val item = pending[position]
                try {
                    withContext(Dispatchers.IO) {
                        if (operation == "move") model.repository.move(item)
                        else {
                            check(contentResolver.delete(Uri.parse(item.uri), null, null) > 0) { "Could not delete image" }
                            model.repository.forget(item.uri)
                        }
                    }
                    position++
                } catch (e: SecurityException) {
                    if (Build.VERSION.SDK_INT == 29 && e is RecoverableSecurityException) {
                        launchConsent(e.userAction.actionIntent.intentSender)
                        return@launch
                    }
                    finishOperation("Access denied: ${e.localizedMessage}")
                    return@launch
                } catch (e: Exception) {
                    finishOperation("Operation failed: ${e.localizedMessage}")
                    return@launch
                }
            }
            finishOperation("Finished processing ${pending.size} screenshots")
        }
    }

    private fun finishOperation(message: String) {
        pending = emptyList()
        operation = ""
        position = 0
        model.message(message)
        model.scan()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OrganizerScreen(
    screenshots: List<Screenshot>, status: String, model: OrganizerViewModel,
    onMove: (List<Screenshot>) -> Unit, onDelete: (List<Screenshot>) -> Unit
) {
    var screen by remember { mutableStateOf("Home") }
    var category by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Screenshot?>(null) }
    var query by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<Pair<String, List<Screenshot>>?>(null) }
    var autoOrganize by remember { mutableStateOf(model.repository.autoOrganize) }
    var autoMove by remember { mutableStateOf(model.repository.autoMove) }
    var age by remember { mutableStateOf(model.repository.ageDays.toString()) }
    var autoMoveRequested by remember { mutableStateOf(emptySet<String>()) }
    val context = androidx.compose.ui.platform.LocalContext.current

    LaunchedEffect(Unit) { model.scan() }
    LaunchedEffect(screenshots, autoMove) {
        val unmoved = screenshots.filter { model.repository.needsMove(it) && it.uri !in autoMoveRequested }
        if (autoMove && unmoved.isNotEmpty()) {
            autoMoveRequested = autoMoveRequested + unmoved.map { it.uri }
            onMove(unmoved)
        }
    }
    Scaffold(topBar = {
        TopAppBar(title = { Text(selected?.category ?: if (screen == "Category") category else screen) },
            navigationIcon = {
                if (screen != "Home" || selected != null) TextButton(onClick = {
                    if (selected != null) selected = null else screen = "Home"
                }) { Text("Back") }
            })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp)) {
            if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall)
            if (selected != null) {
                val item = selected!!
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AsyncImage(model = item.uri, contentDescription = "Screenshot", modifier = Modifier.fillMaxWidth().height(400.dp), contentScale = ContentScale.Fit)
                    Text("Tags: ${item.tags.ifBlank { "None" }}", style = MaterialTheme.typography.titleMedium)
                    Text("Extracted text", style = MaterialTheme.typography.titleMedium)
                    Text(item.text.ifBlank { "No text recognized" })
                }
            } else when (screen) {
                "Home" -> {
                    Row {
                        TextButton(onClick = { screen = "Search" }) { Text("Search") }
                        TextButton(onClick = { screen = "Settings" }) { Text("Settings") }
                        TextButton(onClick = { model.scan() }) { Text("Scan") }
                    }
                    Row {
                        TextButton(onClick = {
                            val duplicates = DuplicateHash.duplicates(screenshots.map { it.uri to it.hash }).toSet()
                            confirm = "Delete duplicates" to screenshots.filter { it.uri in duplicates }
                        }) { Text("Duplicates") }
                        TextButton(onClick = {
                            val cutoff = System.currentTimeMillis() - model.repository.ageDays * 86400000L
                            confirm = "Delete old screenshots" to screenshots.filter { it.date > 0 && it.date < cutoff }
                        }) { Text("Delete old") }
                        TextButton(onClick = { onMove(screenshots.filter { model.repository.needsMove(it) }) }) { Text("Move albums") }
                    }
                    val populated = Classifier.categories.filter { c -> screenshots.any { it.category == c } }
                    if (populated.isEmpty()) Text("No screenshots found. Tap Scan to check again.")
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        populated.forEach { c ->
                            val group = screenshots.filter { it.category == c }
                            Text("$c (${group.size})", Modifier.fillMaxWidth().clickable { category = c; screen = "Category" }.padding(vertical = 12.dp), style = MaterialTheme.typography.titleLarge)
                            Row {
                                group.take(3).forEach { item ->
                                    AsyncImage(item.uri, "Screenshot", Modifier.weight(1f).height(110.dp).clickable { selected = item }, contentScale = ContentScale.Crop)
                                }
                            }
                        }
                    }
                }
                "Category", "Search" -> {
                    if (screen == "Search") OutlinedTextField(query, { query = it }, label = { Text("Search text and tags") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    val shown = if (screen == "Category") screenshots.filter { it.category == category }
                    else screenshots.filter { query.isBlank() || it.text.contains(query, true) || it.tags.contains(query, true) }
                    LazyVerticalGrid(columns = GridCells.Adaptive(110.dp), modifier = Modifier.fillMaxSize()) {
                        items(shown, key = { it.uri }) { item ->
                            AsyncImage(item.uri, "Screenshot", Modifier.padding(2.dp).fillMaxWidth().height(120.dp).clickable { selected = item }, contentScale = ContentScale.Crop)
                        }
                    }
                }
                "Settings" -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Auto-organize")
                        Switch(autoOrganize, onCheckedChange = {
                            autoOrganize = it; model.repository.autoOrganize = it
                            OrganizerApplication.configurePeriodic(context)
                        })
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Auto-move to albums")
                        Switch(autoMove, onCheckedChange = {
                            autoMove = it; model.repository.autoMove = it; autoMoveRequested = emptySet()
                        })
                    }
                    Text("Moving other apps’ images requires Android confirmation.")
                    OutlinedTextField(age, {
                        age = it.filter(Char::isDigit).take(5)
                        age.toIntOrNull()?.takeIf { days -> days > 0 }?.let { days -> model.repository.ageDays = days }
                    }, label = { Text("Old screenshot age (days)") }, singleLine = true)
                }
            }
        }
    }
    confirm?.let { (title, items) ->
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text(title) },
            text = { Text("Permanently delete ${items.size} screenshots? This cannot be undone.") },
            confirmButton = { TextButton(enabled = items.isNotEmpty(), onClick = { confirm = null; onDelete(items) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } })
    }
}
