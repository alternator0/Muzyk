package pl.muzyk.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pl.muzyk.app.model.HiddenStats

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StatsScreen(
    stats: HiddenStats,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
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

                Column {
                    Text(
                        text = "Statystyki gry",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    if (stats.profileName.isNotBlank()) {
                        Text(
                            text = "Profil: ${stats.profileName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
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
                // Czas aktywnej gry
                item {
                    StatsGroupCard(
                        title = "Czas gry",
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            StatTile(
                                label = "Łączny czas gry",
                                value = formatDurationPl(stats.totalActiveSeconds)
                            )
                            StatTile(
                                label = "Średnio dziennie",
                                value = formatDurationPl(stats.avgDailyActiveSeconds)
                            )
                            StatTile(
                                label = "Dzisiaj",
                                value = formatDurationPl(stats.todayActiveSeconds)
                            )
                            StatTile(
                                label = "Ostatnie 7 dni",
                                value = formatDurationPl(stats.last7DaysActiveSeconds)
                            )
                        }
                    }
                }

                // Regularność i serie
                item {
                    StatsGroupCard(
                        title = "Regularność i serie",
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.CalendarMonth,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            StatTile(
                                label = "Aktywne dni",
                                value = "${stats.activeDaysCount}",
                                icon = Icons.Rounded.CalendarMonth
                            )
                            StatTile(
                                label = "Aktualna seria",
                                value = formatDaysPl(stats.currentStreakDays),
                                icon = Icons.Rounded.LocalFireDepartment
                            )
                            StatTile(
                                label = "Najdłuższa seria",
                                value = formatDaysPl(stats.longestStreakDays),
                                icon = Icons.Rounded.LocalFireDepartment
                            )
                        }
                    }
                }

                // Osiągnięcia
                item {
                    StatsGroupCard(
                        title = "Osiągnięcia",
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.EmojiEvents,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            StatTile(
                                label = "Zaliczone utwory",
                                value = "${stats.passedSongsCount}",
                                icon = Icons.Rounded.MusicNote
                            )
                            StatTile(
                                label = "Utwory na 100%",
                                value = "${stats.perfect100SongsCount}",
                                icon = Icons.Rounded.EmojiEvents
                            )
                            StatTile(
                                label = "Łącznie gwiazdek",
                                value = "${stats.totalStars} ★",
                                icon = Icons.Rounded.Star
                            )
                            StatTile(
                                label = "Złote Korony",
                                value = "${stats.goldCrowns}",
                                icon = Icons.Rounded.EmojiEvents
                            )
                            StatTile(
                                label = "Diamentowe Korony",
                                value = "${stats.diamondCrowns}",
                                icon = Icons.Rounded.EmojiEvents
                            )
                        }
                    }
                }

                // Próby i ulubiony utwór
                item {
                    StatsGroupCard(
                        title = "Próby i najczęściej ćwiczony utwór",
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            StatTile(
                                label = "Łącznie podejść",
                                value = "${stats.totalAttempts}"
                            )
                            StatTile(
                                label = "Najczęściej ćwiczony utwór",
                                value = stats.mostPracticedSongTitle.ifBlank { "—" },
                                subtitle = if (stats.mostPracticedSongAttempts > 0) {
                                    "Podejścia: ${stats.mostPracticedSongAttempts}"
                                } else {
                                    "Brak podejść"
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatsGroupCard(
    title: String,
    icon: @Composable () -> Unit,
    content: @Composable () -> Unit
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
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
private fun StatTile(
    label: String,
    value: String,
    subtitle: String? = null,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.widthIn(min = 175.dp, max = 280.dp)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun formatDurationPl(totalSeconds: Long): String {
    val safe = totalSeconds.coerceAtLeast(0L)
    val hours = safe / 3600L
    val minutes = (safe % 3600L) / 60L
    val seconds = safe % 60L
    return when {
        hours > 0L -> "$hours godz. $minutes min"
        minutes > 0L -> "$minutes min $seconds s"
        else -> "$seconds s"
    }
}

private fun formatDaysPl(days: Int): String {
    val safe = days.coerceAtLeast(0)
    return if (safe == 1) "1 dzień" else "$safe dni"
}
