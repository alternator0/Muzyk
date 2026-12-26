import SwiftUI

struct ProfilePickerView: View {
    @Environment(\.muzykPalette) private var palette
    let profiles: [UserProfile]
    let activeProfileId: Int64
    let onSelectProfile: (UserProfile) -> Void
    let onOpenSettings: (() -> Void)?

    private let columns = [GridItem(.adaptive(minimum: 156, maximum: 220), spacing: 14)]

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                HStack(spacing: 10) {
                    Circle()
                        .fill(palette.primary.opacity(0.14))
                        .frame(width: 40, height: 40)
                        .overlay(
                            Image(systemName: "music.note")
                                .font(.system(size: 18, weight: .semibold))
                                .foregroundColor(palette.primary)
                        )
                    Text("Muzyk")
                        .font(.title2.weight(.bold))
                        .foregroundColor(palette.onBackground)
                }

                Spacer()

                if let openSettings = onOpenSettings {
                    Button(action: openSettings) {
                        Label("Ustawienia", systemImage: "gearshape")
                    }
                    .buttonStyle(.bordered)
                }
            }
            .padding(.horizontal, 20)
            .padding(.top, 14)

            Text("Wybierz profil")
                .font(.largeTitle.weight(.bold))
                .foregroundColor(palette.onBackground)
                .padding(.horizontal, 20)
                .padding(.top, 20)

            Text("Kto dzisiaj gra?")
                .font(.body)
                .foregroundColor(palette.onSurfaceVariant)
                .padding(.horizontal, 20)
                .padding(.top, 4)

            if profiles.isEmpty {
                Spacer()
                HStack {
                    Spacer()
                    Text("Brak dostępnych profili.")
                        .foregroundColor(palette.onSurfaceVariant)
                    Spacer()
                }
                Spacer()
            } else {
                ScrollView {
                    LazyVGrid(columns: columns, spacing: 14) {
                        ForEach(profiles) { profile in
                            let isActive = profile.id == activeProfileId
                            Button {
                                onSelectProfile(profile)
                            } label: {
                                VStack(spacing: 10) {
                                    Circle()
                                        .fill(isActive ? palette.primary.opacity(0.18) : palette.surfaceContainerHigh)
                                        .frame(width: 72, height: 72)
                                        .overlay(
                                            Text(ProfileAvatars.avatar(for: profile.avatarIndex))
                                                .font(.system(size: 36))
                                        )

                                    Text(profile.name)
                                        .font(.headline.weight(.semibold))
                                        .foregroundColor(palette.onSurface)
                                        .lineLimit(1)

                                    if isActive {
                                        Label("Aktywny", systemImage: "checkmark.circle.fill")
                                            .font(.caption.weight(.bold))
                                            .foregroundColor(palette.onAccent)
                                            .padding(.horizontal, 10)
                                            .padding(.vertical, 4)
                                            .background(Capsule().fill(palette.accent))
                                    } else {
                                        Spacer().frame(height: 22)
                                    }
                                }
                                .frame(maxWidth: .infinity)
                                .padding(.horizontal, 16)
                                .padding(.vertical, 20)
                                .background(
                                    RoundedRectangle(cornerRadius: 20)
                                        .fill(isActive ? palette.primaryContainer.opacity(0.45) : palette.surface)
                                )
                                .overlay(
                                    RoundedRectangle(cornerRadius: 20)
                                        .stroke(isActive ? palette.primary : palette.outlineVariant, lineWidth: isActive ? 2 : 1)
                                )
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(20)
                }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(palette.background.ignoresSafeArea())
    }
}
