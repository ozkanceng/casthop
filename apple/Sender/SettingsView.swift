import CastHopSender
import SwiftUI

struct SettingsView: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.openURL) private var openURL

    private static let privacyPolicyURL = URL(string: "https://ozkanceng.github.io/casthop/privacy.html")!

    @ViewBuilder private var quality: some View {
        VStack(spacing: Tokens.space4) {
            if case .broadcast = model.phase { NextSessionNote() }
            SectionCard(title: "Picture quality", icon: "sparkles.tv") {
                PresetTile(preset: .best, title: "Best quality",
                           detail: "Sharpest picture, smooth motion. 5 GHz Wi-Fi recommended.")
                PresetTile(preset: .balanced, title: "Balanced",
                           detail: "Sharp text and smooth motion with less data.")
                PresetTile(preset: .weakNetwork, title: "Weak network",
                           detail: "For crowded or 2.4 GHz networks and phone hotspots. Text stays sharp.")
                PresetTile(preset: .ultraLow, title: "Very weak network",
                           detail: "Only if Weak network is not enough. Text stays sharp, motion is less smooth.")
            }
        }
    }

    private var rest: some View {
        VStack(spacing: Tokens.space4) {
            SettingsCard {
                SwitchRow(title: "Play sound on the board",
                          detail: "Video and app sounds play from the board's speakers. Some apps (e.g. calls, some video apps) do not allow their sound to be shared.",
                          icon: "speaker.wave.2.fill", isOn: $model.settings.audioEnabled)
            }
            AdvancedCard()
            SettingsCard {
                SwitchRow(title: "Check for updates automatically",
                          detail: "Quietly notifies you on the home screen when a newer release is available; sends no personal data.",
                          icon: "arrow.down.circle", isOn: $model.autoCheckUpdates)
                Divider()
                updateStatus
            }
            NavigationCard(title: Text("Privacy policy"), icon: "hand.raised") { openURL(Self.privacyPolicyURL) }
        }
    }

    @ViewBuilder private var updateStatus: some View {
        HStack(spacing: Tokens.space3) {
            Group {
                if let status = model.updateStatusMessage { Text(status) } else { Text("Version \(model.version)") }
            }
            .font(.body)
            .foregroundStyle(model.availableUpdate != nil ? Tokens.primary : Tokens.onSurfaceVariant)
            .frame(maxWidth: .infinity, alignment: .leading)
            Button("Check now") { model.checkForUpdatesNow() }
                .buttonStyle(OutlineButtonStyle())
                .fixedSize(horizontal: true, vertical: false)
                .disabled(model.checkingUpdates)
        }
        if model.availableUpdate != nil {
            Button("Update on App Store") { model.openUpdateURL() }
                .buttonStyle(FilledButtonStyle())
        }
    }

    var body: some View {
        SubScreen(title: "Settings", maxWidth: 1120) {
            TwoColumns {
                quality
            } second: {
                rest
            }
        }
    }
}

/// Settings are read when a broadcast starts.
private struct NextSessionNote: View {
    var body: some View {
        HStack(spacing: Tokens.space3) {
            Image(systemName: "info.circle.fill").accessibilityHidden(true)
            Text("Changes take effect the next time you mirror.").font(.body)
        }
        .foregroundStyle(Tokens.onSecondaryContainer)
        .padding(Tokens.space4)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Tokens.secondaryContainer, in: RoundedRectangle(cornerRadius: Tokens.radius))
    }
}

/// A card without a title of its own: its rows say what they are.
private struct SettingsCard<Content: View>: View {
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: Tokens.space3) { content }
            .padding(Tokens.space4)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Tokens.surface, in: RoundedRectangle(cornerRadius: Tokens.radius))
            .overlay(RoundedRectangle(cornerRadius: Tokens.radius).stroke(Tokens.outlineVariant, lineWidth: 1))
    }
}

private struct RowText: View {
    let title: Text
    let detail: Text

    var body: some View {
        VStack(alignment: .leading, spacing: Tokens.space1) {
            title
                .font(.headline)
                .foregroundStyle(Tokens.onSurface)
            detail
                .font(.subheadline)
                .foregroundStyle(Tokens.onSurfaceVariant)
        }
        .fixedSize(horizontal: false, vertical: true) // never cut short in the two columns of an iPad
        .multilineTextAlignment(.leading)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

private struct SwitchRow: View {
    let title: LocalizedStringKey
    let detail: LocalizedStringKey
    var icon: CardIcon?
    @Binding var isOn: Bool

    var body: some View {
        Toggle(isOn: $isOn) {
            HStack(spacing: Tokens.space4) {
                if let icon { IconBadge(icon: icon) }
                RowText(title: Text(title), detail: Text(detail))
            }
        }
        .tint(Tokens.primary)
        .frame(minHeight: Tokens.targetMedium)
    }
}

/// One quality: how strong a network it needs, when to choose it and its frame rate.
private struct PresetTile: View {
    let preset: Preset
    let title: LocalizedStringKey
    let detail: LocalizedStringKey
    @EnvironmentObject private var model: AppModel

    private var recommended: Bool { preset == SenderSettings().preset }

    /// Four rising bars, fewer of them filled for a weaker network.
    private var strength: Double {
        let all = Preset.allCases
        return Double(all.count - (all.firstIndex(of: preset) ?? 0)) / Double(all.count)
    }

    var body: some View {
        let chosen = model.settings.preset == preset
        let shape = RoundedRectangle(cornerRadius: Tokens.radiusSmall)
        Button {
            model.settings.preset = preset
        } label: {
            HStack(spacing: Tokens.space3) {
                Image(systemName: "cellularbars", variableValue: strength)
                    .font(.title3.weight(.semibold))
                    .foregroundStyle(chosen ? Tokens.onPrimaryContainer : Tokens.primary)
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: Tokens.space1) {
                    ViewThatFits(in: .horizontal) {
                        HStack(spacing: Tokens.space2) { heading }
                        VStack(alignment: .leading, spacing: Tokens.space1) { heading }
                    }
                    Text(detail)
                        .font(.subheadline)
                        .foregroundStyle(chosen ? Tokens.onPrimaryContainer : Tokens.onSurfaceVariant)
                }
                .multilineTextAlignment(.leading)
                .frame(maxWidth: .infinity, alignment: .leading)
                VStack(spacing: Tokens.space1) {
                    Image(systemName: chosen ? "checkmark.circle.fill" : "circle")
                        .font(.title3)
                        .foregroundStyle(chosen ? Tokens.primary : Tokens.outline)
                        .accessibilityHidden(true)
                    Text(verbatim: "\(preset.screenFps) fps")
                        .font(.footnote.weight(.semibold))
                        .fixedSize()
                }
            }
            .foregroundStyle(chosen ? Tokens.onPrimaryContainer : Tokens.onSurface)
            .padding(.horizontal, Tokens.space4)
            .padding(.vertical, Tokens.space3)
            .frame(minHeight: Tokens.targetLarge)
            .background(chosen ? Tokens.primaryContainer : Tokens.surfaceLow, in: shape)
            .overlay(shape.strokeBorder(chosen ? Tokens.primary : Tokens.outlineVariant, lineWidth: chosen ? 2 : 1))
            .contentShape(shape)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(chosen ? .isSelected : [])
    }

    @ViewBuilder private var heading: some View {
        Text(title).font(.headline)
        if recommended {
            Text("Recommended")
                .font(.caption.weight(.semibold))
                .fixedSize()
                .foregroundStyle(Tokens.onTertiaryContainer)
                .padding(.horizontal, Tokens.space2)
                .padding(.vertical, 2)
                .background(Tokens.tertiaryContainer, in: Capsule())
        }
    }
}

/// Closed, it says what is set; most teachers never need to open it.
private struct AdvancedCard: View {
    @EnvironmentObject private var model: AppModel
    @State private var open = false

    private var summary: Text {
        let overrides = model.settings.overrides
        var set: [String] = []
        if let side = overrides.longSide { set.append("\(side) px") }
        if let fps = overrides.fps { set.append("\(fps) fps") }
        if let bitrate = overrides.maxBitrateBps { set.append("\(bitrate / 1_000_000) Mbps") }
        if model.encoderOptions.hevc, model.settings.hevcEnabled { set.append("H.265") }
        return set.isEmpty ? Text("Auto") : Text(verbatim: set.joined(separator: " · "))
    }

    var body: some View {
        let options = model.encoderOptions
        SettingsCard {
            DisclosureGroup(isExpanded: $open) {
                VStack(alignment: .leading, spacing: Tokens.space4) {
                    Text("Only values supported by this tablet are shown. The board and network may still lower them.")
                        .font(.subheadline)
                        .foregroundStyle(Tokens.onSurfaceVariant)
                    ChoiceRow(label: "Maximum resolution", values: options.longSides, format: { "\($0) px" },
                              selection: $model.settings.overrides.longSide)
                    ChoiceRow(label: "Frame rate", values: options.fps, format: { "\($0) fps" },
                              selection: $model.settings.overrides.fps)
                    ChoiceRow(label: "Maximum bitrate", values: AppModel.bitrateOptions, format: { "\($0 / 1_000_000) Mbps" },
                              selection: $model.settings.overrides.maxBitrateBps)
                    if options.hevc {
                        Divider()
                        SwitchRow(title: "Use H.265 (experimental)",
                                  detail: "If the board can decode it in hardware, the same quality needs less data. Otherwise H.264 is used.",
                                  isOn: $model.settings.hevcEnabled)
                    }
                    if model.settings.overrides != StreamOverrides() {
                        Button("Set all to Auto") { model.settings.overrides = StreamOverrides() }
                            .buttonStyle(OutlineButtonStyle())
                    }
                }
                .padding(.top, Tokens.space3)
            } label: {
                HStack(spacing: Tokens.space4) {
                    IconBadge(icon: "slider.horizontal.3")
                    RowText(title: Text("Advanced"), detail: summary)
                }
                .frame(minHeight: Tokens.targetMedium)
            }
            .tint(Tokens.onSurfaceVariant)
        }
    }
}

/// "Auto" and the supported values. Unsupported ones are not shown.
private struct ChoiceRow<Value: Hashable>: View {
    let label: LocalizedStringKey
    let values: [Value]
    let format: (Value) -> String
    @Binding var selection: Value?

    var body: some View {
        VStack(alignment: .leading, spacing: Tokens.space2) {
            Text(label)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(Tokens.onSurface)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: Tokens.space2) {
                    chip(Text("Auto"), nil)
                    ForEach(values, id: \.self) { chip(Text(verbatim: format($0)), $0) }
                }
            }
        }
    }

    private func chip(_ label: Text, _ value: Value?) -> some View {
        let selected = selection == value
        return Button { selection = value } label: {
            label
                .font(.subheadline.weight(.medium))
                .foregroundStyle(selected ? Tokens.onPrimary : Tokens.onSurface)
                .padding(.horizontal, Tokens.space4)
                .frame(minHeight: Tokens.targetSmall)
                .background(selected ? Tokens.primary : Tokens.surfaceContainer, in: Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}
