package com.nijoush.app.ui.screens.module4

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.nijoush.app.ui.screens.module1.NijoushAmbientBackground
import com.nijoush.app.ui.screens.module1.PatientHubPalette
import com.nijoush.app.ui.screens.module1.nijoushLiquidGlass
import com.nijoush.app.ui.screens.module1.nijoushSoftGlassSurface
import com.nijoush.app.ui.theme.NijoushColors
import com.nijoush.app.ui.theme.RethinkSansFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private val ActionShape = RoundedCornerShape(22.dp)
private val FrameShape = RoundedCornerShape(22.dp)
private val PillShape = RoundedCornerShape(50)
private val DisabledFill = Color(0xFFD6DCE6)
private val DisabledInk = Color(0xFF6B7280)

/**
 * Module 4 handover chrome. The PDF bitmap path is unchanged.
 * Live blur is limited to the back circle and the patient-id pill.
 */
@Composable
fun HandoverScreen(
    viewModel: HandoverViewModel,
    onBack: () -> Unit,
    onHandoverSaved: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val headerBackdrop = rememberLayerBackdrop()

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage ?: return@LaunchedEffect
        val actionLabel = if (msg.startsWith("Saved to")) "Open" else null
        val result = snackbarHostState.showSnackbar(
            message = msg,
            actionLabel = actionLabel,
            duration = SnackbarDuration.Long,
        )
        if (result == SnackbarResult.ActionPerformed && actionLabel == "Open") {
            val intent = viewModel.buildOpenIntent()
            if (intent != null) {
                runCatching { context.startActivity(intent) }
                    .onFailure {
                        Toast.makeText(context, "No PDF reader app installed", Toast.LENGTH_SHORT).show()
                    }
            }
        }
        viewModel.clearSnackbar()
    }

    val activeFile = uiState.activeArtifact?.file
    val model = uiState.documentModel
    val activeVersionNumber = model?.activeVersion?.versionNumber ?: 1
    val displayCode = model?.displayCode ?: "NJ"
    val patientLine = model?.patientNameOrAlias
        ?.takeIf { it.isNotBlank() }
        ?.let { name -> "$name · ${model.ageYears} yrs" }

    Box(modifier = Modifier.fillMaxSize()) {
        NijoushAmbientBackground(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(headerBackdrop),
        )

        Column(modifier = Modifier.fillMaxSize()) {
            HandoverStickyHeader(
                versionNumber = activeVersionNumber,
                patientLine = patientLine,
                displayCode = displayCode,
                activeTab = uiState.activeTab,
                backdrop = headerBackdrop,
                onBack = onBack,
                onSelectTab = viewModel::selectTab,
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when {
                    uiState.isLoading -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CircularProgressIndicator(color = PatientHubPalette.WarmGold)
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "Preparing the handover",
                                fontFamily = RethinkSansFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp,
                                color = PatientHubPalette.InkSecondary,
                            )
                        }
                    }
                    uiState.errorMessage != null -> {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(horizontal = 24.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .background(NijoushColors.CrimsonTint)
                                .padding(horizontal = 18.dp, vertical = 16.dp),
                        ) {
                            Text(
                                text = uiState.errorMessage.orEmpty(),
                                fontFamily = RethinkSansFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.sp,
                                color = NijoushColors.ClinicalCrimson,
                            )
                        }
                    }
                    activeFile != null -> {
                        LivePdfPagesPreview(
                            pdfFile = activeFile,
                            byteSize = uiState.activeArtifact?.byteSize ?: activeFile.length(),
                        )
                    }
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            )

            HandoverBottomDock(
                activeTab = uiState.activeTab,
                hasDocument = model != null,
                activeFile = activeFile,
                isSavingPdf = uiState.isSavingPdf,
                selectedLanguage = uiState.selectedLanguage,
                isSpeakingAudio = uiState.isSpeakingAudio,
                familyTeachbackConfirmed = uiState.familyTeachbackConfirmed,
                onSelectLanguage = viewModel::selectLanguage,
                onToggleAudio = viewModel::togglePlayAudio,
                onToggleTeachback = { confirmed ->
                    viewModel.toggleFamilyTeachback(confirmed, onRoomUpdated = onHandoverSaved)
                },
                onDownload = { viewModel.downloadActivePdf(onRoomUpdated = onHandoverSaved) },
                onPrint = { viewModel.triggerPrint(context) },
                onShare = {
                    val intent = viewModel.buildShareIntent()
                    if (intent != null) {
                        runCatching { context.startActivity(intent) }
                    }
                },
            )
        }
    }
}

@Composable
private fun HandoverStickyHeader(
    versionNumber: Int,
    patientLine: String?,
    displayCode: String,
    activeTab: HandoverPdfTab,
    backdrop: LayerBackdrop,
    onBack: () -> Unit,
    onSelectTab: (HandoverPdfTab) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xD8FAF9F7),
                        Color(0x88FAF9F7),
                        Color.Transparent,
                    ),
                ),
            )
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .nijoushLiquidGlass(
                        backdrop = backdrop,
                        shape = CircleShape,
                        tintColor = Color(0xBDFFFFFF),
                        blurRadius = 20.dp,
                        refractionHeight = 9.dp,
                        refractionAmount = 14.dp,
                        elevation = 4.dp,
                    )
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = PatientHubPalette.NearBlack,
                    modifier = Modifier.size(20.dp),
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Handover",
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 18.sp,
                        letterSpacing = (-0.3).sp,
                        color = PatientHubPalette.NearBlack,
                        maxLines = 1,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(PillShape)
                            .background(PatientHubPalette.SoftBlueTint)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "v$versionNumber",
                            fontFamily = RethinkSansFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp,
                            color = PatientHubPalette.NearBlack,
                            maxLines = 1,
                        )
                    }
                }
                if (patientLine != null) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = patientLine,
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 12.5.sp,
                        color = PatientHubPalette.InkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .nijoushLiquidGlass(
                        backdrop = backdrop,
                        shape = PillShape,
                        tintColor = PatientHubPalette.GlassBlueFill,
                        blurRadius = 18.dp,
                        refractionHeight = 7.dp,
                        refractionAmount = 12.dp,
                        elevation = 3.dp,
                    )
                    .padding(horizontal = 13.dp, vertical = 10.dp),
            ) {
                Text(
                    text = displayCode,
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.5.sp,
                    color = PatientHubPalette.NearBlack,
                    maxLines = 1,
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .nijoushSoftGlassSurface(
                    shape = FrameShape,
                    tintColor = PatientHubPalette.GlassWhiteFill,
                    elevation = 1.dp,
                )
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SegmentedTabPill(
                label = "Patient Care Card",
                selected = activeTab == HandoverPdfTab.PATIENT_CARE_CARD,
                modifier = Modifier.weight(1f),
                onClick = { onSelectTab(HandoverPdfTab.PATIENT_CARE_CARD) },
            )
            SegmentedTabPill(
                label = "NABH Audit PDF",
                selected = activeTab == HandoverPdfTab.NABH_AUDIT_PDF,
                modifier = Modifier.weight(1f),
                onClick = { onSelectTab(HandoverPdfTab.NABH_AUDIT_PDF) },
            )
        }
    }
}

@Composable
private fun SegmentedTabPill(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .height(40.dp)
            .then(
                if (selected) {
                    Modifier.shadow(
                        elevation = 2.dp,
                        shape = shape,
                        ambientColor = PatientHubPalette.SoftAmbientShadow,
                        spotColor = PatientHubPalette.SoftAmbientShadow,
                    )
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .background(if (selected) PatientHubPalette.White else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontFamily = RethinkSansFamily,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            fontSize = 13.sp,
            color = if (selected) PatientHubPalette.NearBlack else PatientHubPalette.InkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
    }
}

@Composable
private fun HandoverBottomDock(
    activeTab: HandoverPdfTab,
    hasDocument: Boolean,
    activeFile: File?,
    isSavingPdf: Boolean,
    selectedLanguage: HandoverLanguage,
    isSpeakingAudio: Boolean,
    familyTeachbackConfirmed: Boolean,
    onSelectLanguage: (HandoverLanguage) -> Unit,
    onToggleAudio: () -> Unit,
    onToggleTeachback: (Boolean) -> Unit,
    onDownload: () -> Unit,
    onPrint: () -> Unit,
    onShare: () -> Unit,
) {
    val canExport = activeFile != null
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color(0xE8F4F7FC),
                        Color(0xFFF4F7FC),
                    ),
                ),
            )
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (activeTab == HandoverPdfTab.PATIENT_CARE_CARD && hasDocument) {
            PatientCareAudioAndTeachbackStrip(
                selectedLanguage = selectedLanguage,
                isSpeakingAudio = isSpeakingAudio,
                familyTeachbackConfirmed = familyTeachbackConfirmed,
                onSelectLanguage = onSelectLanguage,
                onToggleAudio = onToggleAudio,
                onToggleTeachback = onToggleTeachback,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .weight(1.35f)
                    .height(52.dp)
                    .clip(ActionShape)
                    .background(if (canExport) PatientHubPalette.WarmGold else DisabledFill)
                    .clickable(enabled = canExport && !isSavingPdf, onClick = onDownload),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    if (isSavingPdf) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = PatientHubPalette.White,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = null,
                            tint = if (canExport) PatientHubPalette.White else DisabledInk,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Text(
                        text = if (isSavingPdf) "Saving..." else "Download PDF",
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.5.sp,
                        color = if (canExport) PatientHubPalette.White else DisabledInk,
                        maxLines = 1,
                    )
                }
            }

            GlassActionButton(
                label = "Print",
                icon = Icons.Rounded.Print,
                enabled = canExport,
                modifier = Modifier.weight(0.82f),
                onClick = onPrint,
            )
            GlassActionButton(
                label = "Share",
                icon = Icons.Rounded.Share,
                enabled = canExport,
                modifier = Modifier.weight(0.82f),
                onClick = onShare,
            )
        }
    }
}

@Composable
private fun GlassActionButton(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .height(52.dp)
            .alpha(if (enabled) 1f else 0.42f)
            .nijoushSoftGlassSurface(
                shape = ActionShape,
                tintColor = PatientHubPalette.GlassWhiteFill,
                elevation = 2.dp,
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = PatientHubPalette.NearBlack,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                fontFamily = RethinkSansFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.5.sp,
                color = PatientHubPalette.NearBlack,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun LivePdfPagesPreview(
    pdfFile: File,
    byteSize: Long,
) {
    var pages by remember(pdfFile.absolutePath, byteSize) { mutableStateOf<List<ImageBitmap>>(emptyList()) }
    var renderError by remember(pdfFile.absolutePath, byteSize) { mutableStateOf<String?>(null) }

    LaunchedEffect(pdfFile.absolutePath, byteSize) {
        renderError = null
        val rendered = withContext(Dispatchers.IO) {
            runCatching { renderPdfPagesToBitmaps(pdfFile) }
        }
        rendered.onSuccess { pages = it }
            .onFailure { renderError = it.message ?: "Unable to render PDF preview" }
    }

    val listState = rememberLazyListState()
    val visiblePage by remember(pages.size) {
        derivedStateOf {
            if (pages.isEmpty()) 1 else (listState.firstVisibleItemIndex + 1).coerceIn(1, pages.size)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (renderError != null) {
            Text(
                text = renderError.orEmpty(),
                fontFamily = RethinkSansFamily,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                color = NijoushColors.ClinicalCrimson,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
            )
        } else if (pages.isEmpty()) {
            CircularProgressIndicator(
                color = PatientHubPalette.WarmGold,
                modifier = Modifier.align(Alignment.Center),
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 46.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                itemsIndexed(pages) { index, bitmap ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .nijoushSoftGlassSurface(
                                shape = FrameShape,
                                tintColor = Color(0xC4FFFFFF),
                                elevation = 2.dp,
                            )
                            .padding(6.dp),
                    ) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = "PDF Page ${index + 1}",
                            contentScale = ContentScale.FillWidth,
                            filterQuality = FilterQuality.High,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(595f / 842f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(PatientHubPalette.White),
                        )
                    }
                }
            }

            val kb = (byteSize / 1024L).coerceAtLeast(1L)
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 6.dp)
                    .nijoushSoftGlassSurface(
                        shape = PillShape,
                        tintColor = PatientHubPalette.GlassBlueFill,
                        elevation = 2.dp,
                    )
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Page $visiblePage of ${pages.size}",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.5.sp,
                    color = PatientHubPalette.NearBlack,
                )
                Text(
                    text = "  ·  $kb KB",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 12.5.sp,
                    color = PatientHubPalette.InkSecondary,
                )
            }
        }
    }
}

@Composable
private fun PatientCareAudioAndTeachbackStrip(
    selectedLanguage: HandoverLanguage,
    isSpeakingAudio: Boolean,
    familyTeachbackConfirmed: Boolean,
    onSelectLanguage: (HandoverLanguage) -> Unit,
    onToggleAudio: () -> Unit,
    onToggleTeachback: (Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .nijoushSoftGlassSurface(
                    shape = FrameShape,
                    tintColor = PatientHubPalette.GlassWhiteFill,
                    elevation = 1.dp,
                )
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .padding(end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HandoverLanguage.entries.forEach { lang ->
                    val active = lang == selectedLanguage
                    Box(
                        modifier = Modifier
                            .clip(PillShape)
                            .background(
                                if (active) PatientHubPalette.NearBlack else PatientHubPalette.White.copy(alpha = 0.72f),
                            )
                            .clickable { onSelectLanguage(lang) }
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = lang.label,
                            // Rethink is Latin-only. System sans keeps Telugu, Kannada, Hindi, and Tamil intact.
                            fontFamily = if (lang == HandoverLanguage.ENGLISH) RethinkSansFamily else FontFamily.SansSerif,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.5.sp,
                            color = if (active) PatientHubPalette.White else PatientHubPalette.NearBlack,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .clip(PillShape)
                    .background(
                        if (isSpeakingAudio) PatientHubPalette.NearBlack else PatientHubPalette.SageSoft,
                    )
                    .clickable { onToggleAudio() }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = if (isSpeakingAudio) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = null,
                        tint = if (isSpeakingAudio) PatientHubPalette.White else PatientHubPalette.SageDeep,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (isSpeakingAudio) "Stop" else "Play Audio",
                        fontFamily = RethinkSansFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.5.sp,
                        color = if (isSpeakingAudio) PatientHubPalette.White else PatientHubPalette.SageDeep,
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(FrameShape)
                .background(
                    if (familyTeachbackConfirmed) PatientHubPalette.SageSoft else PatientHubPalette.GlassWhiteFill,
                )
                .clickable { onToggleTeachback(!familyTeachbackConfirmed) }
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = if (familyTeachbackConfirmed) PatientHubPalette.SageDeep else PatientHubPalette.InkMuted,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Family confirmed STOP pills",
                    fontFamily = RethinkSansFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.5.sp,
                    color = if (familyTeachbackConfirmed) PatientHubPalette.SageDeep else PatientHubPalette.NearBlack,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Switch(
                checked = familyTeachbackConfirmed,
                onCheckedChange = onToggleTeachback,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = PatientHubPalette.White,
                    checkedTrackColor = PatientHubPalette.SageDeep,
                    uncheckedThumbColor = PatientHubPalette.White,
                    uncheckedTrackColor = Color(0xFFD5D8DE),
                    uncheckedBorderColor = Color.Transparent,
                ),
            )
        }
    }
}

private fun renderPdfPagesToBitmaps(file: File): List<ImageBitmap> {
    val result = mutableListOf<ImageBitmap>()
    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
        PdfRenderer(pfd).use { renderer ->
            for (i in 0 until renderer.pageCount) {
                renderer.openPage(i).use { page ->
                    // 3x A4 (1785 x 2526) keeps the in-app preview sharp on a phone screen.
                    val scale = 3f
                    val bmpW = (page.width * scale).toInt().coerceAtLeast(1)
                    val bmpH = (page.height * scale).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(AndroidColor.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    result += bitmap.asImageBitmap()
                }
            }
        }
    }
    return result
}
