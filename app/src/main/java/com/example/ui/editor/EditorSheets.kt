package com.example.ui.editor

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.ExportConfig
import com.example.domain.model.ExportFormat
import com.example.domain.model.ExportResolution
import com.example.domain.model.PhotoAsset
import com.example.ui.components.ApertureLogoMark
import com.example.ui.i18n.str
import com.example.ui.theme.ApertureGold
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.PanelElevated
import com.example.ui.theme.PanelSurfaceVariant
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExifInfoSheet(
    asset: PhotoAsset,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = StudioSurface,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                text = str(R.string.exif_title),
                style = MaterialTheme.typography.headlineSmall,
                color = TextPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = asset.displayName,
                style = MaterialTheme.typography.bodyMedium,
                color = ApertureGold
            )
            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = HairlineBorder)
            Spacer(modifier = Modifier.height(12.dp))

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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = TextPrimary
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
        containerColor = StudioSurface,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = str(R.string.export_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimary
                )
                Text(
                    text = "${asset.width}×${asset.height}",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextSecondary
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Format selector
            Text(str(R.string.export_format), style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ExportFormat.entries.forEach { fmt ->
                    val selected = fmt == selectedFormat
                    Surface(
                        onClick = { selectedFormat = fmt },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) ApertureGold else PanelElevated,
                        border = BorderStroke(1.dp, if (selected) ApertureGold else HairlineBorder),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("export_format_${fmt.name.lowercase()}")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = fmt.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) ObsidianBg else TextPrimary
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Quality slider (for lossy formats)
            if (selectedFormat != ExportFormat.PNG) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(str(R.string.export_quality), style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    Text("$quality%", style = MaterialTheme.typography.labelMedium, color = ApertureGold)
                }
                Slider(
                    value = quality.toFloat(),
                    onValueChange = { quality = it.roundToInt() },
                    valueRange = 20f..100f,
                    colors = SliderDefaults.colors(
                        thumbColor = ApertureGold,
                        activeTrackColor = ApertureGold,
                        inactiveTrackColor = HairlineBorder
                    ),
                    modifier = Modifier.testTag("export_quality_slider")
                )
            }

            // Resolution selector
            Text(str(R.string.export_resolution), style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            Spacer(modifier = Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val resItems = listOf(
                    ExportResolution.ORIGINAL to str(R.string.export_res_original),
                    ExportResolution.LARGE_2048 to str(R.string.export_res_large),
                    ExportResolution.MEDIUM_1200 to str(R.string.export_res_medium),
                    ExportResolution.SMALL_800 to str(R.string.export_res_small)
                )
                resItems.chunked(2).forEach { rowItems ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        rowItems.forEach { (res, label) ->
                            val selected = res == selectedResolution
                            Surface(
                                onClick = { selectedResolution = res },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) PanelSurfaceVariant else PanelElevated,
                                border = BorderStroke(1.dp, if (selected) ApertureGold else HairlineBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (selected) ApertureGold else TextPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Watermark toggle
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = PanelElevated,
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ApertureLogoMark(modifier = Modifier.size(22.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = str(R.string.export_watermark),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary
                        )
                    }
                    Switch(
                        checked = includeWatermark,
                        onCheckedChange = { includeWatermark = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = ObsidianBg,
                            checkedTrackColor = ApertureGold
                        ),
                        modifier = Modifier.testTag("export_watermark_switch")
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            when (exportStatus) {
                is ExportStatus.Exporting -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = ApertureGold,
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(str(R.string.exporting_progress), color = TextPrimary)
                    }
                }
                is ExportStatus.SavedToGallery -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SuccessGreen.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = SuccessGreen)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(str(R.string.export_success), color = SuccessGreen)
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }
                is ExportStatus.Error -> {
                    Text(
                        text = "${str(R.string.export_error)}: ${exportStatus.message}",
                        color = ErrorRed,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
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
                OutlinedButton(
                    onClick = { onExportShare(config) },
                    enabled = exportStatus !is ExportStatus.Exporting,
                    border = BorderStroke(1.dp, HairlineBorder),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("export_share_button")
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = null, tint = TextPrimary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(str(R.string.export_share), color = TextPrimary)
                }

                Button(
                    onClick = { onExportGallery(config) },
                    enabled = exportStatus !is ExportStatus.Exporting,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ApertureGold,
                        contentColor = ObsidianBg
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1.3f)
                        .height(52.dp)
                        .testTag("export_save_button")
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(str(R.string.export_save_gallery), style = MaterialTheme.typography.labelLarge)
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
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
