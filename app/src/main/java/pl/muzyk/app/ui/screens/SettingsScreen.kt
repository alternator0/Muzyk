package pl.muzyk.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.muzyk.app.data.AppUpdatePhase
import pl.muzyk.app.data.AppUpdateUiState
import pl.muzyk.app.model.CalibrationPhase
import pl.muzyk.app.model.CalibrationUiState
import pl.muzyk.app.model.MetronomeSettings
import pl.muzyk.app.model.MuzykThemeDef
import pl.muzyk.app.model.ThemeCatalogView
import pl.muzyk.app.model.TimingCalibrationSettings
import pl.muzyk.app.model.UserProfile
import pl.muzyk.app.ui.theme.MuzykThemeRules
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    profiles: List<UserProfile>,
    activeProfileId: Long,
    profilesDisabled: Boolean,
    metronomeSettings: MetronomeSettings,
    timingCalibration: TimingCalibrationSettings,
    calibrationUi: CalibrationUiState,
    midiConnected: Boolean,
    themeCatalogView: ThemeCatalogView,
    selectedThemeId: String,
    remoteCatalogUrl: String,
    isSyncingCatalog: Boolean,
    syncStatusMessage: String?,
    appVersionName: String = "1.0",
    appVersionCode: Int = 1,
    githubUpdateRepo: String = "",
    appUpdateUi: AppUpdateUiState = AppUpdateUiState(),
    onSelectProfile: (Long) -> Unit,
    onAddProfile: (name: String, avatarIndex: Int) -> Unit,
    onRenameProfile: (profileId: Long, newName: String) -> Unit,
    onToggleProfilesDisabled: (Boolean) -> Unit,
    onUpdateMetronomeSettings: (MetronomeSettings) -> Unit,
    onUpdateTimingCalibration: (TimingCalibrationSettings) -> Unit,
    onResetTimingCalibration: () -> Unit,
    onStartCalibration: () -> Unit,
    onCalibrationTap: () -> Unit,
    onApplyCalibration: () -> Unit,
    onCloseCalibration: () -> Unit,
    onSelectTheme: (String) -> Unit,
    onRemoteCatalogUrlChange: (String) -> Unit,
    onSyncCatalog: () -> Unit,
    onGithubUpdateRepoChange: (String) -> Unit = {},
    onCheckAndUpdateApp: () -> Unit = {},
    onInstallDownloadedUpdate: () -> Unit = {},
    onOpenStats: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showAddProfileDialog by remember { mutableStateOf(false) }
    var profileToRename by remember { mutableStateOf<UserProfile?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
        // Top header bar
        Surface(
            tonalElevation = 2.dp,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FilledTonalButton(
                    onClick = onBack,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Wróć",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Wróć")
                }

                Text(
                    text = "Ustawienia",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 860.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. Profiles Section
                item {
                    SettingsSectionCard(
                        title = "Profile graczy",
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = "Wyłącz profile",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Ukrywa wybór profilu przy starcie. Postępy wszystkich profili są bezpiecznie zachowane i nigdy nie są usuwane.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = profilesDisabled,
                                onCheckedChange = onToggleProfilesDisabled
                            )
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            profiles.forEach { profile ->
                                val isActive = profile.id == activeProfileId
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isActive) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerLow
                                    },
                                    border = BorderStroke(
                                        width = if (isActive) 1.5.dp else 1.dp,
                                        color = if (isActive) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onSelectProfile(profile.id) }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Text(
                                            text = ProfileAvatars.avatarFor(profile.avatarIndex),
                                            fontSize = 24.sp
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = profile.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (isActive) {
                                                Text(
                                                    text = "Aktywny profil",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                        if (isActive) {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = "Aktywny",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        } else {
                                            TextButton(onClick = { onSelectProfile(profile.id) }) {
                                                Text("Przełącz")
                                            }
                                        }
                                        IconButton(onClick = { profileToRename = profile }) {
                                            Icon(
                                                imageVector = Icons.Rounded.Edit,
                                                contentDescription = "Zmień nazwę",
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(6.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            OutlinedButton(
                                onClick = { showAddProfileDialog = true }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Dodaj profil")
                            }
                        }
                    }
                }

                // 2. Metronome & 4-beat Count-In Section
                item {
                    SettingsSectionCard(
                        title = "Metronom i wejście 4 uderzeń",
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    ) {
                        val defaultVolPct = (metronomeSettings.defaultVolume * 100f).roundToInt()
                        Text(
                            text = "Domyślna głośność metronomu w grze: $defaultVolPct%",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Slider(
                            value = metronomeSettings.defaultVolume.coerceIn(0f, 1f),
                            onValueChange = { v ->
                                onUpdateMetronomeSettings(
                                    metronomeSettings.copy(defaultVolume = v.coerceIn(0f, 1f))
                                )
                            },
                            valueRange = 0f..1f
                        )
                        Text(
                            text = "Wejście 4 uderzeń zawsze jest słyszalne w trybie normalnym (tryb treningu startuje od razu).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(Modifier.height(8.dp))

                        val countInVolPct = (metronomeSettings.countInVolume * 100f).roundToInt()
                        Text(
                            text = "Głośność wejścia 4 uderzeń: $countInVolPct%",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Slider(
                            value = metronomeSettings.countInVolume.coerceIn(0.25f, 1f),
                            onValueChange = { v ->
                                onUpdateMetronomeSettings(
                                    metronomeSettings.copy(countInVolume = v.coerceIn(0.25f, 1f))
                                )
                            },
                            valueRange = 0.25f..1f
                        )

                        Spacer(Modifier.height(6.dp))

                        Text(
                            text = "Brzmienie kliknięcia",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val styles = listOf(
                                0 to "Klasyczny drewniany",
                                1 to "Delikatny",
                                2 to "Wyraźny dzwonek"
                            )
                            styles.forEach { (styleId, label) ->
                                FilterChip(
                                    selected = metronomeSettings.clickStyle == styleId,
                                    onClick = {
                                        onUpdateMetronomeSettings(
                                            metronomeSettings.copy(clickStyle = styleId)
                                        )
                                    },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                }

                // 2b. Kalibracja opóźnienia i timingu (5 prób na zielone tło)
                item {
                    SettingsSectionCard(
                        title = "Kalibracja opóźnienia i timingu",
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    ) {
                        val medianNote = if (timingCalibration.lastMeasuredMedianMs > 0) {
                            " • Ostatni test: mediana ${timingCalibration.lastMeasuredMedianMs} ms"
                        } else ""
                        Text(
                            text = "Okno trafienia: −${timingCalibration.effectiveEarlyWindowMs} ms przed nutą / +${timingCalibration.effectiveLateWindowMs} ms po nucie$medianNote",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Button(
                            onClick = onStartCalibration,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Kalibruj opóźnienie (5 prób na zielone tło)")
                        }

                        Spacer(Modifier.height(4.dp))

                        Text(
                            text = "Tolerancja błędu: ±${timingCalibration.hitToleranceMs} ms (+${timingCalibration.earlyBonusMs} ms przed nutą)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Slider(
                            value = timingCalibration.hitToleranceMs.toFloat().coerceIn(180f, 400f),
                            onValueChange = { v ->
                                val rounded = (v / 10f).roundToInt() * 10
                                onUpdateTimingCalibration(
                                    timingCalibration.copy(hitToleranceMs = rounded.coerceIn(180, 400))
                                )
                            },
                            valueRange = 180f..400f
                        )

                        val offsetVal = timingCalibration.timingOffsetMs
                        val offsetLabel = if (offsetVal > 0) "+$offsetVal" else "$offsetVal"
                        Text(
                            text = "Przesunięcie oceny: $offsetLabel ms",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Slider(
                            value = offsetVal.toFloat().coerceIn(-200f, 200f),
                            onValueChange = { v ->
                                val rounded = (v / 10f).roundToInt() * 10
                                onUpdateTimingCalibration(
                                    timingCalibration.copy(timingOffsetMs = rounded.coerceIn(-200, 200))
                                )
                            },
                            valueRange = -200f..200f
                        )
                        Text(
                            text = "W prawo (+): gdy czujesz, że musisz opóźniać grę • W lewo (−): gdy zalicza za późno",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedButton(onClick = onResetTimingCalibration) {
                            Text("Przywróć domyślne")
                        }
                    }
                }

                // 3. Tajemnicze Motywy Section (NEVER reveal total theme count!)
                item {
                    val mysteryHint = MuzykThemeRules.mysteryNextThemeHintPl(themeCatalogView)
                    SettingsSectionCard(
                        title = "Tajemnicze Motywy",
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.Palette,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    ) {
                        Text(
                            text = "Zdobywaj gwiazdki w utworach, aby odkrywać nowe motywy kolorystyczne.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            themeCatalogView.unlockedThemes.forEach { theme ->
                                UnlockedThemeCard(
                                    theme = theme,
                                    selected = theme.id == selectedThemeId,
                                    onClick = { onSelectTheme(theme.id) }
                                )
                            }

                            if (themeCatalogView.nextLockedTheme != null && mysteryHint != null) {
                                LockedMysteryThemeCard(hintPl = mysteryHint)
                            }
                        }
                    }
                }

                // 4. Catalog Sync Section
                item {
                    SettingsSectionCard(
                        title = "Nowe utwory (GitHub)",
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.CloudDownload,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    ) {
                        OutlinedTextField(
                            value = remoteCatalogUrl,
                            onValueChange = onRemoteCatalogUrlChange,
                            label = { Text("Adres katalogu (URL)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Button(
                                onClick = onSyncCatalog,
                                enabled = !isSyncingCatalog
                            ) {
                                if (isSyncingCatalog) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text("Sprawdź nowe utwory (GitHub)")
                            }
                        }

                        if (!syncStatusMessage.isNullOrBlank()) {
                            Text(
                                text = syncStatusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // 5. Manual GitHub Releases App Update Section (NO background checks or notifications)
                item {
                    val isBusy = appUpdateUi.phase == AppUpdatePhase.CHECKING ||
                        appUpdateUi.phase == AppUpdatePhase.DOWNLOADING
                    SettingsSectionCard(
                        title = "Aktualizacja aplikacji (GitHub)",
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.SystemUpdate,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    ) {
                        Text(
                            text = "Zainstalowana wersja: v$appVersionName (build $appVersionCode)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "Aktualizacje są sprawdzane wyłącznie ręcznie po kliknięciu przycisku (bez powiadomień).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedTextField(
                            value = githubUpdateRepo,
                            onValueChange = onGithubUpdateRepoChange,
                            label = { Text("Repozytorium GitHub (np. user/Muzyk)") },
                            placeholder = { Text("uzytkownik/Muzyk") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (appUpdateUi.phase == AppUpdatePhase.DOWNLOADING) {
                            LinearProgressIndicator(
                                progress = { appUpdateUi.downloadProgress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onCheckAndUpdateApp,
                                enabled = !isBusy
                            ) {
                                if (isBusy) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text("Aktualizuj aplikację")
                            }

                            if (appUpdateUi.phase == AppUpdatePhase.NEEDS_INSTALL_PERMISSION && appUpdateUi.hasDownloadedApk) {
                                FilledTonalButton(onClick = onInstallDownloadedUpdate) {
                                    Text("Zainstaluj pobraną aktualizację")
                                }
                            }
                        }

                        if (!appUpdateUi.statusMessage.isNullOrBlank()) {
                            Text(
                                text = appUpdateUi.statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (appUpdateUi.phase == AppUpdatePhase.ERROR) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }

                // 6. Subtle / hidden entry at the bottom: "Statystyki gry"
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.7f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onOpenStats)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.BarChart,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Statystyki gry",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = "Otwórz",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddProfileDialog) {
        AddProfileDialog(
            onDismiss = { showAddProfileDialog = false },
            onConfirm = { name, avatarIndex ->
                onAddProfile(name, avatarIndex)
                showAddProfileDialog = false
            }
        )
    }

    val renamingProfile = profileToRename
    if (renamingProfile != null) {
        RenameProfileDialog(
            currentName = renamingProfile.name,
            onDismiss = { profileToRename = null },
            onConfirm = { newName ->
                onRenameProfile(renamingProfile.id, newName)
                profileToRename = null
            }
        )
    }

        if (calibrationUi.active) {
            TimingCalibrationOverlay(
                calibrationUi = calibrationUi,
                earlyBonusMs = timingCalibration.earlyBonusMs,
                midiConnected = midiConnected,
                onTap = onCalibrationTap,
                onApply = onApplyCalibration,
                onRestart = onStartCalibration,
                onCancel = onCloseCalibration
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimingCalibrationOverlay(
    calibrationUi: CalibrationUiState,
    earlyBonusMs: Int,
    midiConnected: Boolean,
    onTap: () -> Unit,
    onApply: () -> Unit,
    onRestart: () -> Unit,
    onCancel: () -> Unit
) {
    val bgColor = when (calibrationUi.phase) {
        CalibrationPhase.GREEN_NOW -> Color(0xFF22C55E)
        CalibrationPhase.TOO_EARLY -> Color(0xFFF59E0B)
        else -> MaterialTheme.colorScheme.surface
    }
    val fgColor = when (calibrationUi.phase) {
        CalibrationPhase.GREEN_NOW, CalibrationPhase.TOO_EARLY -> Color.White
        else -> MaterialTheme.colorScheme.onSurface
    }
    val subColor = fgColor.copy(alpha = 0.85f)
    val canTap = calibrationUi.phase == CalibrationPhase.WAITING_FOR_GREEN ||
        calibrationUi.phase == CalibrationPhase.GREEN_NOW

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .clickable(enabled = canTap, onClick = onTap)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.widthIn(max = 520.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = when (calibrationUi.phase) {
                    CalibrationPhase.WAITING_FOR_GREEN -> "Czekaj na zielone tło..."
                    CalibrationPhase.GREEN_NOW -> "WCIŚNIJ TERAZ!"
                    CalibrationPhase.TOO_EARLY -> "Za wcześnie — spróbuj jeszcze raz"
                    CalibrationPhase.TRIAL_RECORDED -> "${calibrationUi.lastTrialMs ?: 0} ms — zapisano!"
                    CalibrationPhase.FINISHED -> "Kalibracja zakończona!"
                    CalibrationPhase.IDLE -> ""
                },
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = fgColor
            )

            if (calibrationUi.phase != CalibrationPhase.FINISHED) {
                Text(
                    text = if (midiConnected) {
                        "Wciśnij dowolny klawisz na pianinie (MIDI)"
                    } else {
                        "Wciśnij klawisz MIDI lub dotknij ekran"
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = subColor
                )
            }

            // 5 progress circles
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(calibrationUi.totalTrials) { idx ->
                    val done = idx < calibrationUi.recordedTrialsMs.size
                    val isCurrent = idx == calibrationUi.currentTrialIndex && calibrationUi.phase != CalibrationPhase.FINISHED
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    done -> fgColor
                                    isCurrent -> fgColor.copy(alpha = 0.45f)
                                    else -> fgColor.copy(alpha = 0.18f)
                                }
                            )
                    )
                }
            }

            if (calibrationUi.recordedTrialsMs.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    calibrationUi.recordedTrialsMs.forEachIndexed { idx, ms ->
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = fgColor.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = "#${idx + 1}: ${ms} ms",
                                style = MaterialTheme.typography.labelMedium,
                                color = fgColor,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            if (calibrationUi.phase == CalibrationPhase.FINISHED) {
                val recTol = calibrationUi.recommendedToleranceMs
                val recEarly = (recTol + earlyBonusMs).coerceIn(180, 460)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Mediana: ${calibrationUi.computedMedianMs} ms • Średnia: ${calibrationUi.computedAvgMs} ms",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Proponowane okno: −$recEarly ms przed nutą / +$recTol ms po nucie",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(onClick = onApply) {
                        Text("Zastosuj wynik")
                    }
                    OutlinedButton(onClick = onRestart) {
                        Text("Powtórz 5 prób")
                    }
                    TextButton(onClick = onCancel) {
                        Text("Anuluj")
                    }
                }
            } else {
                OutlinedButton(onClick = onCancel) {
                    Text("Anuluj", color = fgColor)
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    icon: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        tonalElevation = 1.dp,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                icon()
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            content()
        }
    }
}

@Composable
private fun UnlockedThemeCard(
    theme: MuzykThemeDef,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .widthIn(min = 175.dp, max = 230.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ThemeSwatchDot(Color(theme.primaryArgb))
                ThemeSwatchDot(Color(theme.secondaryArgb))
                ThemeSwatchDot(Color(theme.accentArgb))
                Spacer(Modifier.weight(1f))
                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Wybrany",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Text(
                text = theme.namePl,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = theme.subtitlePl,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LockedMysteryThemeCard(hintPl: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.widthIn(min = 210.dp, max = 280.dp)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Tajemniczy motyw",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = hintPl,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ThemeSwatchDot(color: Color) {
    Box(
        modifier = Modifier
            .size(16.dp)
            .clip(CircleShape)
            .background(color)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddProfileDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String, avatarIndex: Int) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var selectedAvatarIndex by remember { mutableIntStateOf(0) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Dodaj profil") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nazwa profilu") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Wybierz awatar",
                    style = MaterialTheme.typography.labelLarge
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ProfileAvatars.AVATARS.forEachIndexed { index, emoji ->
                        val selected = index == selectedAvatarIndex
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            border = BorderStroke(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { selectedAvatarIndex = index }
                        ) {
                            Text(
                                text = emoji,
                                fontSize = 24.sp,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name.trim(), selectedAvatarIndex) },
                enabled = name.trim().isNotEmpty()
            ) {
                Text("Dodaj")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Anuluj")
            }
        }
    )
}

@Composable
private fun RenameProfileDialog(
    currentName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember(currentName) { mutableStateOf(currentName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Zmień nazwę profilu") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nowa nazwa") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name.trim()) },
                enabled = name.trim().isNotEmpty()
            ) {
                Text("Zapisz")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Anuluj")
            }
        }
    )
}
