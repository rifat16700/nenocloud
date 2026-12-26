package com.drdisagree.teledrive.presentation.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.core.media.FacePerson
import com.drdisagree.teledrive.core.media.FaceRecognitionBridge
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.presentation.components.BottomBarSnackbarHost
import com.drdisagree.teledrive.presentation.components.FileGridItem
import com.drdisagree.teledrive.presentation.components.FileListItem
import com.drdisagree.teledrive.presentation.components.glass.GlassAlertDialog
import com.drdisagree.teledrive.presentation.components.glass.GlassScaffold
import com.drdisagree.teledrive.presentation.components.glass.GlassToolbarItem
import com.drdisagree.teledrive.presentation.components.glass.GlassToolbarTitle
import com.drdisagree.teledrive.presentation.components.glass.SlidingGlassSegmentBar
import com.drdisagree.teledrive.presentation.preview.PreviewSequence
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonProfileScreen(
    faceId: String,
    onOpenFile: (String, PreviewSequence) -> Unit,
    onOpenClientDrive: (String) -> Unit,
    onBack: () -> Unit
) {
    val fileRepository = koinInject<FileRepository>()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var allPeople by remember { mutableStateOf<List<FacePerson>>(emptyList()) }
    var person by remember {
        mutableStateOf(FacePerson(id = faceId, name = faceId, sampleCount = 0))
    }
    var photos by remember { mutableStateOf<List<DriveFile>>(emptyList()) }
    var videos by remember { mutableStateOf<List<DriveFile>>(emptyList()) }
    var clientFolderId by remember { mutableStateOf<String?>(null) }
    var clientFiles by remember { mutableStateOf<List<DriveFile>>(emptyList()) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var showEditDialog by remember { mutableStateOf(false) }
    var showMergeDialog by remember { mutableStateOf(false) }
    var reloadKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(faceId, reloadKey) {
        val loadedPeople = withContext(Dispatchers.IO) {
            runCatching { FaceRecognitionBridge.recognizer?.listPeople().orEmpty() }
                .getOrDefault(emptyList())
        }
        allPeople = loadedPeople
        val current = loadedPeople.firstOrNull { it.id == faceId }
            ?: FacePerson(id = faceId, name = faceId, sampleCount = 0)
        person = current

        photos = runCatching {
            fileRepository.observeFiles(
                FileQuerySpec(
                    categories = listOf(FileCategory.IMAGE),
                    faceId = faceId,
                    showHidden = true,
                    sortField = FileSortField.DATE_TAKEN,
                    sortDirection = SortDirection.DESCENDING
                )
            ).first()
        }.getOrDefault(emptyList())

        videos = runCatching {
            fileRepository.observeFiles(
                FileQuerySpec(
                    categories = listOf(FileCategory.VIDEO),
                    faceId = faceId,
                    showHidden = true,
                    sortField = FileSortField.DATE_TAKEN,
                    sortDirection = SortDirection.DESCENDING
                )
            ).first()
        }.getOrDefault(emptyList())

        val folderId = withContext(Dispatchers.IO) {
            runCatching { fileRepository.ensurePersonDriveFolderId(faceId, current.name) }.getOrNull()
        }
        clientFolderId = folderId
        clientFiles = if (folderId != null) {
            runCatching {
                fileRepository.observeFiles(
                    FileQuerySpec(
                        folderId = folderId,
                        filterByFolder = true,
                        showHidden = true,
                        showArchived = true,
                        sortField = FileSortField.DATE_MODIFIED,
                        sortDirection = SortDirection.DESCENDING
                    )
                ).first()
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
    }

    if (showEditDialog) {
        PersonProfileDialog(
            person = person,
            onSave = { updated ->
                showEditDialog = false
                scope.launch {
                    val saved = withContext(Dispatchers.IO) {
                        FaceRecognitionBridge.recognizer?.updatePersonProfile(updated) == true
                    }
                    if (saved) {
                        reloadKey++
                        snackbarHostState.showSnackbar("Saved profile for ${updated.name.ifBlank { faceId }}")
                    }
                }
            },
            onDismiss = { showEditDialog = false }
        )
    }

    if (showMergeDialog) {
        val candidates = allPeople.filter { it.id != faceId }
        GlassAlertDialog(
            onDismissRequest = { showMergeDialog = false },
            title = { Text("Merge another face into ${person.name}") },
            text = {
                if (candidates.isEmpty()) {
                    Text("No other face profiles available to merge.")
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(candidates, key = { it.id }) { candidate ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showMergeDialog = false
                                        scope.launch {
                                            val merged = withContext(Dispatchers.IO) {
                                                FaceRecognitionBridge.recognizer?.mergePeople(candidate.id, faceId) == true
                                            }
                                            val retagged = withContext(Dispatchers.IO) {
                                                runCatching { fileRepository.mergeFaceTags(candidate.id, faceId) }
                                                    .getOrDefault(0)
                                            }
                                            reloadKey++
                                            snackbarHostState.showSnackbar(
                                                if (merged) "Merged ${candidate.name} ($retagged item(s) updated)"
                                                else "Could not merge profiles"
                                            )
                                        }
                                    }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(12.dp)
                                ) {
                                    Text(
                                        text = "${candidate.name} (${candidate.id})",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${candidate.sampleCount} item(s)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMergeDialog = false }) { Text("Close") }
            }
        )
    }

    GlassScaffold(
        snackbarHost = { BottomBarSnackbarHost(hostState = snackbarHostState, applyInset = false) },
        topBar = {
            TopAppBar(
                title = {
                    GlassToolbarTitle {
                        Text(person.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = {
                    GlassToolbarItem {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                actions = {
                    GlassToolbarItem {
                        Row {
                            IconButton(onClick = { showMergeDialog = true }) {
                                Icon(Icons.Filled.MergeType, contentDescription = "Merge face")
                            }
                            IconButton(onClick = { showEditDialog = true }) {
                                Icon(Icons.Filled.Edit, contentDescription = "Edit profile")
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 24.dp
            ),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                PersonHeaderCard(
                    person = person,
                    photoCount = photos.size,
                    videoCount = videos.size,
                    fileCount = clientFiles.size,
                    onEdit = { showEditDialog = true }
                )
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                ) {
                    SlidingGlassSegmentBar(
                        labels = listOf("Photos", "Videos", "Files & Notes"),
                        selectedIndex = selectedTab,
                        onSelectIndex = { selectedTab = it }
                    )
                }
            }

            when (selectedTab) {
                0 -> {
                    if (photos.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            EmptyProfileTab("No photos tagged with ${person.name} yet.")
                        }
                    } else {
                        val seq = PreviewSequence(
                            categories = listOf(FileCategory.IMAGE),
                            sortField = FileSortField.DATE_TAKEN,
                            sortDirection = SortDirection.DESCENDING
                        )
                        items(photos, key = { it.id }) { file ->
                            FileGridItem(
                                file = file,
                                selected = false,
                                checked = false,
                                compact = true,
                                onClick = { onOpenFile(file.id, seq) },
                                onLongClick = {}
                            )
                        }
                    }
                }

                1 -> {
                    if (videos.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            EmptyProfileTab("No videos tagged with ${person.name} yet.")
                        }
                    } else {
                        val seq = PreviewSequence(
                            categories = listOf(FileCategory.VIDEO),
                            sortField = FileSortField.DATE_TAKEN,
                            sortDirection = SortDirection.DESCENDING
                        )
                        items(videos, key = { it.id }) { file ->
                            FileGridItem(
                                file = file,
                                selected = false,
                                checked = false,
                                compact = true,
                                onClick = { onOpenFile(file.id, seq) },
                                onLongClick = {}
                            )
                        }
                    }
                }

                else -> {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    text = "Client Drive Space (NanoDrive/People/$faceId)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Upload documents, contracts, or notes specifically for ${person.name}. Isolated from main Files.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(10.dp))
                                Button(
                                    enabled = clientFolderId != null,
                                    onClick = { clientFolderId?.let(onOpenClientDrive) }
                                ) {
                                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Open Client Drive Folder")
                                }
                            }
                        }
                    }
                    if (clientFiles.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            EmptyProfileTab("No files or notes uploaded for ${person.name} yet.")
                        }
                    } else {
                        val seq = PreviewSequence(
                            folderId = clientFolderId,
                            filterByFolder = true,
                            sortField = FileSortField.DATE_MODIFIED,
                            sortDirection = SortDirection.DESCENDING
                        )
                        items(clientFiles, key = { it.id }, span = { GridItemSpan(maxLineSpan) }) { file ->
                            FileListItem(
                                file = file,
                                selected = false,
                                selectionMode = false,
                                onClick = { onOpenFile(file.id, seq) },
                                onLongClick = {}
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonHeaderCard(
    person: FacePerson,
    photoCount: Int,
    videoCount: Int,
    fileCount: Int,
    onEdit: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onEdit)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Text(
                        text = person.name.take(1).uppercase(),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = person.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = buildString {
                            append(person.id)
                            if (person.relationship.isNotBlank()) append(" · ${person.relationship}")
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "$photoCount photos · $videoCount videos · $fileCount files",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            val details = listOfNotNull(
                person.phone.takeIf { it.isNotBlank() }?.let { "Phone: $it" },
                person.email.takeIf { it.isNotBlank() }?.let { "Email: $it" },
                person.address.takeIf { it.isNotBlank() }?.let { "Address: $it" },
                person.birthday.takeIf { it.isNotBlank() }?.let { "Birthday: $it" },
                person.notes.takeIf { it.isNotBlank() }?.let { "Notes: $it" }
            )
            if (details.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                details.forEach { line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Tap to add phone, email, address, relationship, birthday, and notes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun EmptyProfileTab(message: String) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 36.dp, horizontal = 16.dp)
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
