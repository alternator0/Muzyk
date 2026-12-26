import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

extension Color {
    init(argbHex hex: UInt32, alpha: Double = 1.0) {
        let r = Double((hex >> 16) & 0xFF) / 255.0
        let g = Double((hex >> 8) & 0xFF) / 255.0
        let b = Double(hex & 0xFF) / 255.0
        self.init(.sRGB, red: r, green: g, blue: b, opacity: alpha)
    }

    var perceivedLuminance: Double {
        #if canImport(UIKit)
        var r: CGFloat = 0
        var g: CGFloat = 0
        var b: CGFloat = 0
        var a: CGFloat = 0
        UIColor(self).getRed(&r, green: &g, blue: &b, alpha: &a)
        return 0.2126 * Double(r) + 0.7152 * Double(g) + 0.0722 * Double(b)
        #else
        return 0.5
        #endif
    }

    var cgColorSafe: CGColor {
        #if canImport(UIKit)
        return UIColor(self).cgColor
        #else
        return CGColor(gray: 0.2, alpha: 1.0)
        #endif
    }
}

struct MuzykPalette: Equatable {
    let def: MuzykThemeDef

    var isDark: Bool { def.isDark }
    var primary: Color { Color(argbHex: def.primaryHex) }
    var secondary: Color { Color(argbHex: def.secondaryHex) }
    var accent: Color { Color(argbHex: def.accentHex) }
    var background: Color { Color(argbHex: def.backgroundHex) }
    var surface: Color { Color(argbHex: def.surfaceHex) }

    var onPrimary: Color {
        primary.perceivedLuminance > 0.45 ? Color(argbHex: 0x0F172A) : .white
    }

    var onSecondary: Color {
        secondary.perceivedLuminance > 0.45 ? Color(argbHex: 0x0F172A) : .white
    }

    var onAccent: Color {
        accent.perceivedLuminance > 0.50 ? Color(argbHex: 0x111827) : .white
    }

    var onBackground: Color {
        isDark ? Color(argbHex: 0xF1F5F9) : Color(argbHex: 0x0F172A)
    }

    var onSurface: Color {
        isDark ? Color(argbHex: 0xF8FAFC) : Color(argbHex: 0x0F172A)
    }

    var onSurfaceVariant: Color {
        isDark ? Color(argbHex: 0xCBD5E1) : Color(argbHex: 0x475569)
    }

    var surfaceContainerLow: Color {
        isDark ? blend(background, with: surface, ratio: 0.55) : blend(surface, with: background, ratio: 0.65)
    }

    var surfaceContainer: Color {
        isDark ? surface : background
    }

    var surfaceContainerHigh: Color {
        isDark ? blend(surface, with: .white, ratio: 0.08) : blend(background, with: primary, ratio: 0.07)
    }

    var primaryContainer: Color {
        blend(surface, with: primary, ratio: isDark ? 0.28 : 0.16)
    }

    var secondaryContainer: Color {
        blend(surface, with: secondary, ratio: isDark ? 0.26 : 0.16)
    }

    var tertiaryContainer: Color {
        blend(surface, with: accent, ratio: isDark ? 0.24 : 0.22)
    }

    var outline: Color {
        isDark ? Color(argbHex: 0x475569) : Color(argbHex: 0x94A3B8)
    }

    var outlineVariant: Color {
        isDark ? Color(argbHex: 0x334155) : Color(argbHex: 0xCBD5E1)
    }

    var hitGreen: Color {
        isDark ? Color(argbHex: 0x22C55E) : Color(argbHex: 0x16A34A)
    }

    var missedGray: Color {
        Color(argbHex: 0x94A3B8, alpha: 0.65)
    }

    var loopEndAmber: Color {
        Color(argbHex: 0xF59E0B)
    }

    var colorScheme: ColorScheme {
        isDark ? .dark : .light
    }

    private func blend(_ a: Color, with b: Color, ratio: Double) -> Color {
        #if canImport(UIKit)
        var r1: CGFloat = 0, g1: CGFloat = 0, b1: CGFloat = 0, a1: CGFloat = 0
        var r2: CGFloat = 0, g2: CGFloat = 0, b2: CGFloat = 0, a2: CGFloat = 0
        UIColor(a).getRed(&r1, green: &g1, blue: &b1, alpha: &a1)
        UIColor(b).getRed(&r2, green: &g2, blue: &b2, alpha: &a2)
        let t = CGFloat(max(0, min(1, ratio)))
        return Color(
            .sRGB,
            red: Double(r1 + (r2 - r1) * t),
            green: Double(g1 + (g2 - g1) * t),
            blue: Double(b1 + (b2 - b1) * t),
            opacity: 1.0
        )
        #else
        return a
        #endif
    }
}

private struct MuzykPaletteKey: EnvironmentKey {
    static let defaultValue = MuzykPalette(def: MuzykThemeCatalog.findById("classic_light"))
}

extension EnvironmentValues {
    var muzykPalette: MuzykPalette {
        get { self[MuzykPaletteKey.self] }
        set { self[MuzykPaletteKey.self] = newValue }
    }
}
