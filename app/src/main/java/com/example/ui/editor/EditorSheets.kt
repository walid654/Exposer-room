package com.example.ui.editor

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.model.ExportConfig
import com.example.domain.model.ExportFormat
import com.example.domain.model.ExportResolution
import com.example.domain.model.PhotoAsset
import com.example.ui.components.RetroAmberButton
import com.example.ui.components.RetroApertureIcon
import com.example.ui.components.RetroButton
import com.example.ui.components.RetroChip
import com.example.ui.components.RetroCloseIcon
import com.example.ui.components.RetroSlider
import com.example.ui.components.RetroToggleRow
import com.example.ui.i18n.str
import com.example.ui.theme.FrauncesFontFamily
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.RetroTheme
import com.example.ui.theme.retroBodyFontFamily
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExifInfoSheet(
    asset: PhotoAsset,
    onDismiss: () -> Unit
) {
    val c = RetroTheme.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.panel,
        contentColor = c.ink,
        scrimColor = c.sheetBackdrop,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = str(R.string.exif_title),
                        fontFamily = FrauncesFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 22.sp,
                        color = c.ink
                    )
                    Text(
                        text = asset.displayName,
                        fontFamily = IbmPlexMonoFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        color = c.accentOrange
                    )
                }
                RetroButton(
                    onClick = onDismiss,
                    minHeight = 40.dp,
                    cornerRadius = 10.dp,
                    contentPaddingHorizontal = 10.dp,
                    contentDescription = str(R.string.close)
                ) {
                    RetroCloseIcon(color = c.ink, size = 16.dp)
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = c.edge.copy(alpha = 0.55f))
            Spacer(modifier = Modifier.height(8.dp))

            ExifRow(
                label = str(R.string.exif_dimensions),
                value = "${asset.width} × ${asset.height} (${String.format("%.1f", asset.megapixels)} MP)"
            )
            ExifRow(
                label = str(R.string.exif_camera),
                value = asset.exif.camera ?: str(R.string.exif_unknown)
            )
            ExifRow(
                label = str(R.string.exif_exposure),
                value = asset.exif.formattedExposureLine() ?: str(R.string.exif_unknown)
            )
            ExifRow(
                label = str(R.string.exif_date),
                value = asset.exif.dateTaken ?: str(R.string.exif_unknown)
            )
            ExifRow(
                label = str(R.string.exif_size),
                value = formatFileSize(asset.fileSizeBytes)
            )
            Spacer(modifier = Modifier.height(18.dp))
        }
    }
}

@Composable
private fun ExifRow(label: String, value: String) {
    val c = RetroTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label.uppercase(),
            fontFamily = retroBodyFontFamily(),
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.sp,
            color = c.muted
        )
        Text(
            text = value,
            fontFamily = IbmPlexMonoFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.sp,
            color = c.ink
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportSheet(
    asset: PhotoAsset,
    exportStatus: ExportStatus,
    onExportGallery: (ExportConfig) -> Unit,
    onExportShare: (ExportConfig) -> Unit,
    onClearStatus: () -> Unit,
    onDismiss: () -> Unit
) {
    val c = RetroTheme.colors
    val context = LocalContext.current
    var selectedFormat by remember { mutableStateOf(ExportFormat.JPEG) }
    var quality by remember { mutableIntStateOf(92) }
    var selectedResolution by remember { mutableStateOf(ExportResolution.ORIGINAL) }
    var includeWatermark by remember { mutableStateOf(false) }

    LaunchedEffect(exportStatus) {
        if (exportStatus is ExportStatus.ReadyToShare) {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = selectedFormat.mimeType
                putExtra(Intent.EXTRA_STREAM, exportStatus.uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, context.getString(R.string.export_share)))
            onClearStatus()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.panel,
        contentColor = c.ink,
        scrimColor = c.sheetBackdrop,
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header: Fraunces 900 title + dimensions + Close button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = str(R.string.export_title),
                        fontFamily = FrauncesFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 22.sp,
                        color = c.ink
                    )
                    Text(
                        text = "${asset.width} × ${asset.height} PX",
                        fontFamily = IbmPlexMonoFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 10.sp,
                        letterSpacing = 1.sp,
                        color = c.muted
                    )
                }
                RetroButton(
                    onClick = onDismiss,
                    minHeight = 40.dp,
                    cornerRadius = 10.dp,
                    contentPaddingHorizontal = 10.dp,
                    contentDescription = str(R.string.close)
                ) {
                    RetroCloseIcon(color = c.ink, size = 16.dp)
                }
            }

            // Format selector (JPEG / PNG / WEBP)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = str(R.string.export_format).uppercase(),
                    fontFamily = retroBodyFontFamily(),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.sp,
                    letterSpacing = 1.1.sp,
                    color = c.muted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    ExportFormat.entries.forEach { fmt ->
                        RetroChip(
                            label = fmt.label,
                            selected = fmt == selectedFormat,
                            minHeight = 44.dp,
                            fontSize = 12.sp,
                            testTag = "export_format_${fmt.name.lowercase()}",
                            onClick = { selectedFormat = fmt },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Quality slider (10..100% for lossy formats)
            if (selectedFormat != ExportFormat.PNG) {
                RetroSlider(
                    label = str(R.string.export_quality),
                    value = quality.toFloat(),
                    valueRange = 10f..100f,
                    defaultValue = 92f,
                    formattedValue = "$quality%",
                    onValueChange = { quality = it.roundToInt() },
                    onValueChangeFinished = {},
                    testTag = "export_quality_slider"
                )
            }

            // Resolution selector (2x2 grid)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = str(R.string.export_resolution).uppercase(),
                    fontFamily = retroBodyFontFamily(),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.sp,
                    letterSpacing = 1.1.sp,
                    color = c.muted
                )
                val resItems = listOf(
                    ExportResolution.ORIGINAL to "ORIGINAL",
                    ExportResolution.LARGE_2048 to "LARGE 2048px",
                    ExportResolution.MEDIUM_1200 to "MEDIUM 1200px",
                    ExportResolution.SMALL_800 to "SMALL 800px"
                )
                resItems.chunked(2).forEach { rowItems ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        rowItems.forEach { (res, label) ->
                            RetroChip(
                                label = label,
                                selected = res == selectedResolution,
                                minHeight = 44.dp,
                                fontSize = 10.sp,
                                onClick = { selectedResolution = res },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // Exposure Watermark toggle row
            RetroToggleRow(
                title = str(R.string.export_watermark),
                checked = includeWatermark,
                onToggle = { includeWatermark = !includeWatermark },
                leadingContent = {
                    RetroApertureIcon(
                        modifier = Modifier.size(22.dp),
                        strokeColor = c.ink,
                        innerFillColor = c.badgeBg
                    )
                },
                testTag = "export_watermark_switch"
            )

            // Export status feedback
            when (exportStatus) {
                is ExportStatus.Exporting -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.inset)
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = c.accentOrange,
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.5.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = str(R.string.exporting_progress),
                            fontFamily = retroBodyFontFamily(),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            color = c.ink
                        )
                    }
                }
                is ExportStatus.SavedToGallery -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.success.copy(alpha = 0.14f))
                            .border(1.dp, c.success.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = c.success, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = str(R.string.export_success),
                            fontFamily = retroBodyFontFamily(),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            color = c.success
                        )
                    }
                }
                is ExportStatus.Error -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.danger.copy(alpha = 0.12f))
                            .border(1.dp, c.danger.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .padding(12.dp)
                    ) {
                        Text(
                            text = "${str(R.string.export_error)}: ${exportStatus.message}",
                            fontFamily = retroBodyFontFamily(),
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            color = c.danger
                        )
                    }
                }
                else -> Unit
            }

            val config = ExportConfig(
                format = selectedFormat,
                quality = quality,
                resolution = selectedResolution,
                includeWatermark = includeWatermark
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                RetroButton(
                    onClick = { onExportShare(config) },
                    enabled = exportStatus !is ExportStatus.Exporting,
                    minHeight = 50.dp,
                    modifier = Modifier.weight(1f),
                    testTag = "export_share_button"
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = null, tint = c.ink, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = str(R.string.export_share).uppercase(),
                        fontFamily = retroBodyFontFamily(),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        letterSpacing = 0.6.sp,
                        color = c.ink
                    )
                }

                RetroAmberButton(
                    onClick = { onExportGallery(config) },
                    enabled = exportStatus !is ExportStatus.Exporting,
                    minHeight = 50.dp,
                    modifier = Modifier.weight(1.35f),
                    testTag = "export_save_button"
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = null, tint = c.amberInk, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = str(R.string.export_save_gallery).uppercase(),
                        fontFamily = retroBodyFontFamily(),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                        letterSpacing = 0.5.sp,
                        color = c.amberInk,
                        maxLines = 1
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "${String.format("%.1f", kb)} KB"
    val mb = kb / 1024.0
    return "${String.format("%.2f", mb)} MB"
}
