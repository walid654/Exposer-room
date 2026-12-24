package com.example.ui.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.domain.model.PhotoAsset
import com.example.ui.components.RetroAmberButton
import com.example.ui.components.RetroApertureIcon
import com.example.ui.components.RetroAppBackground
import com.example.ui.components.RetroButton
import com.example.ui.components.RetroFolderIcon
import com.example.ui.components.RetroPanelCard
import com.example.ui.components.RetroStatusDot
import com.example.ui.components.RetroThemeToggleButton
import com.example.ui.components.RetroWordmark
import com.example.ui.i18n.str
import com.example.ui.theme.FrauncesFontFamily
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.RetroTheme
import com.example.ui.theme.retroBodyFontFamily
import java.io.File

@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpenPhoto: (String) -> Unit
) {
    val c = RetroTheme.colors
    val photos by viewModel.photos.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val languageCode by viewModel.languageCode.collectAsStateWithLifecycle()
    val isDarkTheme by viewModel.isDarkTheme.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var pendingDeletePhoto by remember { mutableStateOf<PhotoAsset?>(null) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(10)
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importMultiple(uris) { importedId ->
                onOpenPhoto(importedId)
            }
        }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importPhoto(uri) { importedId ->
                onOpenPhoto(importedId)
            }
        }
    }

    val importFailedMsg = str(R.string.import_failed)
    LaunchedEffect(uiState.importError) {
        val err = uiState.importError
        if (err != null) {
            snackbarHostState.showSnackbar("$importFailedMsg: $err")
            viewModel.clearError()
        }
    }

    RetroAppBackground(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                // ===== HEADER: Wordmark + Theme Toggle + Folder Button =====
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        RetroWordmark(fontSize = 34.sp)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = if (languageCode == "bn") str(R.string.library_subtitle).uppercase() else "PHASE 1 STUDIO",
                            fontFamily = retroBodyFontFamily(),
                            fontWeight = FontWeight.Medium,
                            fontSize = 10.sp,
                            letterSpacing = 2.8.sp,
                            color = c.muted,
                            maxLines = 1
                        )
                    }

                    RetroThemeToggleButton(
                        isDark = isDarkTheme,
                        onToggle = viewModel::toggleTheme,
                        testTag = "home_theme_toggle"
                    )

                    RetroButton(
                        onClick = { openDocumentLauncher.launch(arrayOf("image/*")) },
                        cornerRadius = 10.dp,
                        edgeDepth = 3.dp,
                        minHeight = 44.dp,
                        contentPaddingHorizontal = 12.dp,
                        testTag = "import_file_button",
                        contentDescription = str(R.string.import_file)
                    ) {
                        RetroFolderIcon(color = c.ink, size = 20.dp)
                    }
                }

                // ===== MAIN DARKROOM PANEL =====
                RetroPanelCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    cornerRadius = 22.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Top panel header: ● DARKROOM + language toggle pill
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                RetroStatusDot(
                                    color = c.accentOrange,
                                    haloColor = c.dotHalo,
                                    size = 10.dp
                                )
                                Text(
                                    text = "DARKROOM",
                                    fontFamily = IbmPlexMonoFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 11.sp,
                                    letterSpacing = 1.76.sp,
                                    color = c.ink
                                )
                            }

                            // Preserve existing EN / বাংলা toggle in retro style
                            RetroButton(
                                onClick = {
                                    viewModel.setLanguage(if (languageCode == "en") "bn" else "en")
                                },
                                cornerRadius = 8.dp,
                                edgeDepth = 2.dp,
                                minHeight = 34.dp,
                                contentPaddingHorizontal = 10.dp,
                                testTag = "language_toggle_button",
                                contentDescription = str(R.string.language_label)
                            ) {
                                Text(
                                    text = if (languageCode == "en") "EN / বাং" else "বাং / EN",
                                    fontFamily = retroBodyFontFamily(),
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 10.sp,
                                    color = c.ink
                                )
                            }
                        }

                        // Body: Golden Darkroom Hero (empty) OR Library Grid + compact golden header
                        if (photos.isEmpty()) {
                            DarkroomHeroCard(
                                languageCode = languageCode,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            )
                        } else {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                // Compact golden darkroom status strip
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(c.darkroomTop, c.darkroomMid, c.darkroomBottom)
                                            )
                                        )
                                        .border(1.dp, c.goldEdge, RoundedCornerShape(12.dp))
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    RetroApertureIcon(
                                        modifier = Modifier.size(30.dp),
                                        strokeColor = c.darkroomLogo,
                                        innerFillColor = c.darkroomBottom
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = str(R.string.empty_library_title),
                                            fontFamily = FrauncesFontFamily,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 16.sp,
                                            color = c.goldInk,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${photos.size} PHOTO${if (photos.size == 1) "" else "S"} IN LIBRARY",
                                            fontFamily = IbmPlexMonoFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 10.sp,
                                            letterSpacing = 1.sp,
                                            color = c.goldInk.copy(alpha = 0.8f)
                                        )
                                    }
                                }

                                LazyVerticalGrid(
                                    columns = GridCells.Adaptive(minSize = 136.dp),
                                    contentPadding = PaddingValues(bottom = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f)
                                ) {
                                    items(photos, key = { it.id }) { photo ->
                                        RetroLibraryPhotoCard(
                                            photo = photo,
                                            onClick = { onOpenPhoto(photo.id) },
                                            onDelete = { pendingDeletePhoto = photo }
                                        )
                                    }
                                }
                            }
                        }

                        // Bottom action buttons inside Darkroom card
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            RetroAmberButton(
                                onClick = {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                                minHeight = 50.dp,
                                testTag = if (photos.isEmpty()) "empty_import_photo_button" else "import_photo_fab"
                            ) {
                                Text(
                                    text = "+ ${str(R.string.import_photo).uppercase()}",
                                    fontFamily = retroBodyFontFamily(),
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    letterSpacing = 1.04.sp,
                                    color = c.amberInk
                                )
                            }

                            RetroButton(
                                onClick = { openDocumentLauncher.launch(arrayOf("image/*")) },
                                modifier = Modifier.fillMaxWidth(),
                                minHeight = 48.dp,
                                testTag = "empty_import_file_button"
                            ) {
                                Text(
                                    text = str(R.string.import_file).uppercase(),
                                    fontFamily = retroBodyFontFamily(),
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    letterSpacing = 1.04.sp,
                                    color = c.ink
                                )
                            }
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(16.dp)
        )

        if (uiState.isImporting) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(c.sheetBackdrop),
                contentAlignment = Alignment.Center
            ) {
                RetroPanelCard(cornerRadius = 18.dp) {
                    Column(
                        modifier = Modifier.padding(horizontal = 28.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = c.accentOrange, strokeWidth = 3.dp)
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = str(R.string.importing_photo),
                            fontFamily = retroBodyFontFamily(),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            color = c.ink
                        )
                    }
                }
            }
        }
    }

    pendingDeletePhoto?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeletePhoto = null },
            containerColor = c.panel,
            titleContentColor = c.ink,
            textContentColor = c.muted,
            shape = RoundedCornerShape(18.dp),
            title = {
                Text(
                    text = str(R.string.remove_confirm_title),
                    fontFamily = FrauncesFontFamily,
                    fontWeight = FontWeight.Black,
                    fontSize = 20.sp,
                    color = c.ink
                )
            },
            text = {
                Text(
                    text = str(R.string.remove_confirm_body),
                    fontFamily = retroBodyFontFamily(),
                    fontSize = 12.sp,
                    color = c.muted
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deletePhoto(target.id)
                        pendingDeletePhoto = null
                    }
                ) {
                    Text(
                        text = str(R.string.remove).uppercase(),
                        fontFamily = retroBodyFontFamily(),
                        fontWeight = FontWeight.SemiBold,
                        color = c.danger
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletePhoto = null }) {
                    Text(
                        text = str(R.string.cancel).uppercase(),
                        fontFamily = retroBodyFontFamily(),
                        fontWeight = FontWeight.SemiBold,
                        color = c.ink
                    )
                }
            }
        )
    }
}

@Composable
private fun DarkroomHeroCard(
    languageCode: String,
    modifier: Modifier = Modifier
) {
    val c = RetroTheme.colors
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.verticalGradient(
                    0f to c.darkroomTop,
                    0.45f to c.darkroomMid,
                    1f to c.darkroomBottom
                )
            )
            .border(1.dp, c.goldEdge, RoundedCornerShape(14.dp))
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            RetroApertureIcon(
                modifier = Modifier.size(100.dp),
                strokeColor = c.darkroomLogo,
                innerFillColor = c.darkroomBottom
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = str(R.string.empty_library_title),
                fontFamily = if (languageCode == "bn") retroBodyFontFamily() else FrauncesFontFamily,
                fontWeight = FontWeight.Black,
                fontSize = 29.sp,
                lineHeight = 31.sp,
                letterSpacing = (-0.5).sp,
                color = c.goldInk,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = str(R.string.empty_library_body),
                fontFamily = retroBodyFontFamily(),
                fontWeight = FontWeight.Medium,
                fontSize = 12.sp,
                lineHeight = 19.sp,
                color = c.goldInk,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun RetroLibraryPhotoCard(
    photo: PhotoAsset,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val c = RetroTheme.colors
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.86f)
            .shadow(3.dp, shape, ambientColor = c.panelShadow, spotColor = c.panelShadow)
            .clip(shape)
            .background(c.photoBg)
            .border(1.5.dp, c.edge.copy(alpha = 0.7f), shape)
            .clickable(onClick = onClick)
            .testTag("library_photo_card_${photo.id}")
    ) {
        AsyncImage(
            model = File(photo.proxyFilePath),
            contentDescription = photo.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        // Bottom warm dark scrim
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color(0xCC1E1810))
                    )
                )
        )

        // Top badges & delete icon button (48.dp touch target)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (photo.editParams.isEdited) {
                Box(
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .background(c.badgeBg, RoundedCornerShape(5.dp))
                        .border(0.8.dp, c.goldEdge, RoundedCornerShape(5.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = str(R.string.edited_badge).uppercase(),
                        fontFamily = retroBodyFontFamily(),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 9.sp,
                        letterSpacing = 0.6.sp,
                        color = c.badgeInk
                    )
                }
            } else {
                Spacer(Modifier.width(1.dp))
            }

            IconButton(onClick = onDelete) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .background(Color(0xB31E1810), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = str(R.string.remove_from_library),
                        tint = Color(0xFFEEE9DF),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomStart)
                .padding(horizontal = 9.dp, vertical = 8.dp)
        ) {
            Text(
                text = photo.displayName,
                fontFamily = IbmPlexMonoFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
                color = Color(0xFFEEE9DF),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${photo.width}×${photo.height} • ${String.format("%.1f", photo.megapixels)} MP",
                fontFamily = IbmPlexMonoFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 9.sp,
                color = Color(0xFFD5CEBF),
                maxLines = 1
            )
        }
    }
}
