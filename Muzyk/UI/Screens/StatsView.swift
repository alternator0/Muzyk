import SwiftUI

struct StatsView: View {
    @Environment(\.muzykPalette) private var palette
    let stats: HiddenStats
    let onBack: () -> Void

    private let tileColumns = [GridItem(.adaptive(minimum: 170, maximum: 280), spacing: 12)]

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 12) {
                Button(action: onBack) {
                    Label("Wróć", systemImage: "chevron.left")
                }
                .buttonStyle(.bordered)

                VStack(alignment: .leading, spacing: 1) {
                    Text("Statystyki gry")
                        .font(.title2.weight(.bold))
                        .foregroundColor(palette.onSurface)
                    if !stats.profileName.isEmpty {
                        Text("Profil: \(stats.profileName)")
                            .font(.caption)
                            .foregroundColor(palette.onSurfaceVariant)
                    }
                }
                Spacer()
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .background(palette.surfaceContainerLow)

            ScrollView {
                VStack(spacing: 16) {
                    groupCard(title: "Czas gry", icon: "clock") {
                        statTile(label: "Łączny czas gry", value: formatDurationPl(stats.totalActiveSeconds))
                        statTile(label: "Średnio dziennie", value: formatDurationPl(stats.avgDailyActiveSeconds))
                        statTile(label: "Dzisiaj", value: formatDurationPl(stats.todayActiveSeconds))
                        statTile(label: "Ostatnie 7 dni", value: formatDurationPl(stats.last7DaysActiveSeconds))
                    }

                    groupCard(title: "Regularność i serie", icon: "calendar") {
                        statTile(label: "Aktywne dni", value: "\(stats.activeDaysCount)", icon: "calendar")
                        statTile(label: "Aktualna seria", value: formatDaysPl(stats.currentStreakDays), icon: "flame")
                        statTile(label: "Najdłuższa seria", value: formatDaysPl(stats.longestStreakDays), icon: "flame")
                    }

                    groupCard(title: "Osiągnięcia", icon: "trophy") {
                        statTile(label: "Zaliczone utwory", value: "\(stats.passedSongsCount)", icon: "music.note")
                        statTile(label: "Utwory na 100%", value: "\(stats.perfect100SongsCount)", icon: "trophy")
                        statTile(label: "Łącznie gwiazdek", value: "\(stats.totalStars) ★", icon: "star")
                        statTile(label: "Złote Korony", value: "\(stats.goldCrowns)", icon: "trophy")
                        statTile(label: "Diamentowe Korony", value: "\(stats.diamondCrowns)", icon: "diamond")
                    }

                    groupCard(title: "Próby i najczęściej ćwiczony utwór", icon: "music.note") {
                        statTile(label: "Łącznie podejść", value: "\(stats.totalAttempts)")
                        statTile(
                            label: "Najczęściej ćwiczony utwór",
                            value: stats.mostPracticedSongTitle.isEmpty ? "—" : stats.mostPracticedSongTitle,
                            subtitle: stats.mostPracticedSongAttempts > 0 ? "Podejścia: \(stats.mostPracticedSongAttempts)" : "Brak podejść"
                        )
                    }
                }
                .frame(maxWidth: 860)
                .padding(16)
                .frame(maxWidth: .infinity)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(palette.background.ignoresSafeArea())
    }

    private func groupCard<Content: View>(title: String, icon: String, @ViewBuilder content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Label(title, systemImage: icon)
                .font(.headline.weight(.bold))
                .foregroundColor(palette.onSurface)
            LazyVGrid(columns: tileColumns, spacing: 12) {
                content()
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 16).fill(palette.surface))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(palette.outlineVariant, lineWidth: 1))
    }

    private func statTile(label: String, value: String, subtitle: String? = nil, icon: String? = nil) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 5) {
                if let icon = icon {
                    Image(systemName: icon)
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundColor(palette.primary)
                }
                Text(label)
                    .font(.caption)
                    .foregroundColor(palette.onSurfaceVariant)
                    .lineLimit(2)
            }
            Text(value)
                .font(.title3.weight(.bold))
                .foregroundColor(palette.onSurface)
                .lineLimit(2)
            if let subtitle = subtitle {
                Text(subtitle)
                    .font(.caption2)
                    .foregroundColor(palette.onSurfaceVariant)
            }
        }
        .padding(12)
        .frame(maxWidth: .infinity, minHeight: 74, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 12).fill(palette.surfaceContainerLow))
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(palette.outlineVariant, lineWidth: 1))
    }

    private func formatDurationPl(_ totalSeconds: Int64) -> String {
        let safe = max(0, totalSeconds)
        let hours = safe / 3600
        let minutes = (safe % 3600) / 60
        let seconds = safe % 60
        if hours > 0 { return "\(hours) godz. \(minutes) min" }
        if minutes > 0 { return "\(minutes) min \(seconds) s" }
        return "\(seconds) s"
    }

    private func formatDaysPl(_ days: Int) -> String {
        let safe = max(0, days)
        return safe == 1 ? "1 dzień" : "\(safe) dni"
    }
}
