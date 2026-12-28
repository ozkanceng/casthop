import CastHopSender
import ReplayKit
import SwiftUI

/// The system's start button. Only it may open the broadcast sheet. It covers the styled label, which stays visible.
private struct BroadcastPicker: UIViewRepresentable {
    static let extensionId = "com.sorumatik.casthop.broadcast"

    func makeUIView(context: Context) -> RPSystemBroadcastPickerView {
        let picker = RPSystemBroadcastPickerView(frame: .zero)
        picker.preferredExtension = Self.extensionId
        picker.showsMicrophoneButton = false
        for case let button as UIButton in picker.subviews {
            button.setImage(nil, for: .normal)
            button.setImage(nil, for: .highlighted)
        }
        return picker
    }

    func updateUIView(_ view: RPSystemBroadcastPickerView, context: Context) {
        for case let button as UIButton in view.subviews { button.frame = view.bounds }
    }
}

struct HomeView: View {
    @EnvironmentObject private var model: AppModel
    @State private var renaming: RememberedReceiver?
    @State private var showingUpdateSheet = false

    private var idle: Bool {
        switch model.phase {
        case .idle, .ended: return true
        default: return false
        }
    }

    var body: some View {
        GeometryReader { geometry in
            ScrollView {
                Group {
                    if idle {
                        ConnectView(wide: geometry.size.width >= Tokens.wideLayout,
                                    onRequestRename: { renaming = $0 },
                                    onOpenUpdateDetails: { showingUpdateSheet = true })
                    } else {
                        SessionView().frame(maxWidth: Tokens.contentWidth)
                    }
                }
                .frame(maxWidth: .infinity)
                .padding(Tokens.space5)
            }
        }
        .background(Tokens.background.ignoresSafeArea())
        .navigationTitle(Text(verbatim: "CastHop"))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .principal) { AppTitle() }
            if idle {
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button { model.path.append(.guide) } label: {
                        Image(systemName: "questionmark.circle")
                    }
                    .accessibilityLabel(Text("How do I connect?"))
                    Button { model.path.append(.settings) } label: {
                        Image(systemName: "gearshape")
                    }
                    .accessibilityLabel(Text("Settings"))
                }
            }
        }
        .sheet(item: $renaming) { receiver in
            RenameBoardSheet(rawName: receiver.name, currentNickname: receiver.nickname) { newName in
                model.rename(receiver, nickname: newName)
            }
        }
        .sheet(isPresented: $showingUpdateSheet) {
            if let release = model.availableUpdate {
                UpdateDetailSheet(
                    release: release,
                    onUpdateNow: { model.openUpdateURL() },
                    onSkipVersion: { model.skipAvailableUpdate() }
                )
            }
        }
        .onAppear {
            if idle && !model.receivers.isEmpty { model.startPassivePresence() }
        }
        .onDisappear {
            model.stopPassivePresence()
        }
        .onChange(of: idle) { _, isIdle in
            if isIdle && !model.receivers.isEmpty {
                model.startPassivePresence()
            } else {
                model.stopPassivePresence()
            }
        }
        .onChange(of: model.receivers.isEmpty) { _, empty in
            if empty {
                model.stopPassivePresence()
            } else if idle {
                model.startPassivePresence()
            }
        }
    }
}

/// With no connection: what went wrong, the last board, the other boards and the ways to a new one.
private struct ConnectView: View {
    let wide: Bool
    let onRequestRename: (RememberedReceiver) -> Void
    let onOpenUpdateDetails: () -> Void
    @EnvironmentObject private var model: AppModel

    private var ended: (failure: MirrorFailure?, shown: Bool) {
        if case .ended(let failure) = model.phase { return (failure, true) }
        return (nil, false)
    }

    @ViewBuilder private var notices: some View {
        if let release = model.visibleUpdate {
            UpdateBanner(
                release: release,
                onOpenDetails: onOpenUpdateDetails,
                onUpdateNow: { model.openUpdateURL() },
                onDismiss: { model.dismissUpdateForSession() }
            )
            .transition(.move(edge: .top).combined(with: .opacity))
        }
        // An error comes first, with the way out.
        if ended.shown {
            ConnectionErrorCard(
                failure: ended.failure,
                onRetry: { model.retryLast() },
                onManualIp: {
                    model.dismiss()
                    model.path.append(.manualIp)
                },
                onGuide: { model.path.append(.guide) },
                onDismiss: { model.dismiss() }
            )
            if ended.failure != nil {
                Button("OK") { model.dismiss() }
                    .font(.subheadline.weight(.semibold))
                    .frame(minHeight: Tokens.targetSmall)
            }
        }
    }

    @ViewBuilder private var first: some View {
        notices
        if let primary = model.sortedReceivers.first {
            PrimaryBoardCard(receiver: primary, online: isOnline(primary), onRename: { onRequestRename(primary) })
                .id(primary.id)
        } else {
            Welcome(showsPicture: ended.failure == nil)
        }
    }

    @ViewBuilder private var second: some View {
        let boards = model.sortedReceivers
        if boards.isEmpty {
            SectionCard(title: "Connect in 3 steps", icon: "list.number") { StepList(steps: GuideSteps.qr) }
            WhiteboardLink()
            NavigationCard(title: Text("How do I connect?"), subtitle: Text("Step-by-step guide and common problems"),
                           icon: "questionmark.circle") { model.path.append(.guide) }
        } else {
            if boards.count > 1 {
                SectionTitle("Other boards")
                ForEach(boards.dropFirst()) { receiver in
                    BoardRow(receiver: receiver, online: isOnline(receiver), onRename: { onRequestRename(receiver) })
                }
            }
            SectionTitle("Connect to a new board")
            NewBoardButtons(withQr: true)
            WhiteboardLink()
        }
        Text("Version \(model.version)")
            .font(.caption)
            .foregroundStyle(Tokens.onSurfaceVariant)
    }

    private func isOnline(_ receiver: RememberedReceiver) -> Bool { model.onlineFingerprints.contains(receiver.fingerprint) }

    var body: some View {
        if wide {
            HStack(alignment: .top, spacing: Tokens.space5 + Tokens.space2) {
                VStack(spacing: Tokens.space4) { first }.frame(maxWidth: .infinity)
                VStack(spacing: Tokens.space4) { second }.frame(maxWidth: .infinity)
            }
            .frame(maxWidth: 1120)
        } else {
            VStack(spacing: Tokens.space4) {
                first
                second
            }
            .frame(maxWidth: Tokens.contentWidth)
        }
    }
}

/// Also without a connection, to prepare a lesson.
private struct WhiteboardLink: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        NavigationCard(title: Text("Whiteboard"), subtitle: Text("Write and open PDFs"),
                       icon: "scribble.variable") { model.path.append(.whiteboard) }
    }
}

private struct SectionTitle: View {
    let title: LocalizedStringKey

    init(_ title: LocalizedStringKey) { self.title = title }

    var body: some View {
        Text(title)
            .font(.headline)
            .foregroundStyle(Tokens.onSurface)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.top, Tokens.space2)
            .accessibilityAddTraits(.isHeader)
    }
}

/// No board yet: what the app does and the one button to begin with.
private struct Welcome: View {
    let showsPicture: Bool
    @EnvironmentObject private var model: AppModel

    var body: some View {
        if showsPicture {
            MirrorPicture()
                .frame(maxWidth: 260)
                .padding(.vertical, Tokens.space2)
            Text("Mirror your tablet screen to the classroom whiteboard, wirelessly.")
                .font(.title3.weight(.semibold))
                .multilineTextAlignment(.center)
                .foregroundStyle(Tokens.onSurface)
                .fixedSize(horizontal: false, vertical: true)
        }
        Button {
            model.openScanner()
        } label: {
            Label("Connect to board", systemImage: "qrcode.viewfinder")
        }
        .buttonStyle(FilledButtonStyle())
        NewBoardButtons(withQr: false)
        ContentChoice(color: Tokens.onSurface)
    }
}

/// The ways to a board that is not remembered, equally wide.
private struct NewBoardButtons: View {
    let withQr: Bool
    @EnvironmentObject private var model: AppModel

    var body: some View {
        HStack(spacing: Tokens.space3) {
            if withQr {
                way("QR", icon: "qrcode.viewfinder", spoken: "New board with QR") { model.openScanner() }
            }
            way("Code", icon: .boardCode, spoken: "Connect with code (no QR)") {
                model.dismiss()
                model.path.append(.discover)
            }
            way("IP", icon: "network", spoken: "Connect by IP address") {
                model.dismiss()
                model.path.append(.manualIp)
            }
        }
    }

    private func way(_ title: LocalizedStringKey, icon: CardIcon, spoken: LocalizedStringKey,
                     action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: Tokens.space2) {
                CardIconView(icon: icon).font(.title2)
                Text(title).lineLimit(1).minimumScaleFactor(0.6)
            }
            .padding(.vertical, Tokens.space3)
        }
        .buttonStyle(OutlineButtonStyle())
        .accessibilityLabel(Text(spoken))
    }
}

/// What the next connection sends, whichever way it is made.
private struct ContentChoice: View {
    let color: Color
    @EnvironmentObject private var model: AppModel

    var body: some View {
        VStack(alignment: .leading, spacing: Tokens.space2) {
            Text("What to mirror?")
                .font(.headline)
                .accessibilityAddTraits(.isHeader)
            HStack(spacing: Tokens.space1) {
                option("Screen", icon: "ipad.landscape", camera: false)
                option("Camera", icon: "camera.fill", camera: true)
            }
            .padding(Tokens.space1)
            .background(Tokens.surface, in: RoundedRectangle(cornerRadius: Tokens.radius))
            .overlay(RoundedRectangle(cornerRadius: Tokens.radius).stroke(Tokens.outlineVariant, lineWidth: 1))
            if model.cameraMode {
                Text("Sends the camera instead of the screen, for showing books, notebooks and papers.")
                    .font(.subheadline)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .foregroundStyle(color)
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func option(_ title: LocalizedStringKey, icon: String, camera: Bool) -> some View {
        let selected = model.cameraMode == camera
        return Button {
            model.cameraMode = camera
        } label: {
            Label(title, systemImage: icon)
                .font(.headline)
                .lineLimit(1)
                .minimumScaleFactor(0.6)
                .foregroundStyle(selected ? Tokens.onSecondaryContainer : Tokens.onSurface)
                .padding(.horizontal, Tokens.space2)
                .frame(maxWidth: .infinity, minHeight: Tokens.targetSmall)
                .background(selected ? Tokens.secondaryContainer : .clear, in: RoundedRectangle(cornerRadius: Tokens.radiusSmall))
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

/// The board of this lesson: the one on this network, else the favourite or last used one.
private struct PrimaryBoardCard: View {
    let receiver: RememberedReceiver
    let online: Bool
    let onRename: () -> Void
    @EnvironmentObject private var model: AppModel
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var shownSince = Date()

    /// A board that comes online takes this place, maybe under a finger already on its way: that tap must not mirror
    /// to another classroom.
    private static let swapGuard: TimeInterval = 0.6

    var body: some View {
        VStack(alignment: .leading, spacing: Tokens.space5) {
            HStack(alignment: .top, spacing: Tokens.space3) {
                // Large text needs the width for the name.
                if !typeSize.isAccessibilitySize {
                    Image(systemName: boardKindIcon(receiver.kind))
                        .font(.title)
                        .accessibilityHidden(true)
                }
                VStack(alignment: .leading, spacing: Tokens.space1) {
                    Text(verbatim: receiver.displayName)
                        .font(.title2.weight(.semibold))
                        .lineLimit(3)
                        .accessibilityAddTraits(.isHeader)
                    BoardSubtitle(receiver: receiver, color: Tokens.onPrimaryContainer)
                    if online { OnlineBadge() }
                }
                Spacer(minLength: 0)
                BoardMenu(receiver: receiver, color: Tokens.onPrimaryContainer, onRename: onRename)
            }
            ContentChoice(color: Tokens.onPrimaryContainer)
            Button {
                if Date().timeIntervalSince(shownSince) >= Self.swapGuard { model.connect(receiver) }
            } label: {
                Label("Mirror", systemImage: "play.fill")
            }
            .buttonStyle(FilledButtonStyle())
        }
        .foregroundStyle(Tokens.onPrimaryContainer)
        .padding(Tokens.space4 + Tokens.space1)
        .background(Tokens.primaryContainer, in: RoundedRectangle(cornerRadius: Tokens.space5))
    }
}

/// Another remembered board: one tap connects to it, the rest is in its menu.
private struct BoardRow: View {
    let receiver: RememberedReceiver
    let online: Bool
    let onRename: () -> Void
    @EnvironmentObject private var model: AppModel
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        HStack(spacing: 0) {
            Button {
                model.connect(receiver)
            } label: {
                HStack(spacing: Tokens.space3) {
                    if !typeSize.isAccessibilitySize {
                        Image(systemName: boardKindIcon(receiver.kind))
                            .font(.title3)
                            .foregroundStyle(Tokens.primary)
                            .accessibilityHidden(true)
                    }
                    VStack(alignment: .leading, spacing: Tokens.space1) {
                        Text(verbatim: receiver.displayName)
                            .font(.headline)
                            .foregroundStyle(Tokens.onSurface)
                            .lineLimit(typeSize.isAccessibilitySize ? 2 : 1)
                        BoardSubtitle(receiver: receiver, color: Tokens.onSurfaceVariant)
                        if online && typeSize.isAccessibilitySize { OnlineBadge() }
                    }
                    Spacer(minLength: 0)
                    if online && !typeSize.isAccessibilitySize { OnlineBadge() }
                }
                .padding(.leading, Tokens.space4)
                .padding(.vertical, Tokens.space2)
                .frame(minHeight: Tokens.targetLarge)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityHint(Text("Mirror"))
            BoardMenu(receiver: receiver, color: Tokens.onSurfaceVariant, onRename: onRename)
        }
        .background(Tokens.surface, in: RoundedRectangle(cornerRadius: Tokens.radius))
        .overlay(RoundedRectangle(cornerRadius: Tokens.radius).stroke(Tokens.outlineVariant, lineWidth: 1))
    }
}

/// Address and short id: boards of one school often share a name.
private struct BoardSubtitle: View {
    let receiver: RememberedReceiver
    let color: Color

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: Tokens.space1) {
            if receiver.favorite {
                Image(systemName: "star.fill")
                    .font(.caption)
                    .foregroundStyle(Tokens.secondary)
                    .accessibilityLabel(Text("Favorite"))
            }
            Text(verbatim: BoardIdentity.subtitle(hosts: receiver.hosts, fingerprintOrPrefix: receiver.fingerprint,
                                                  rawName: receiver.name, nickname: receiver.nickname))
                .font(.subheadline.monospacedDigit())
                .foregroundStyle(color)
                .lineLimit(2)
        }
    }
}

private struct OnlineBadge: View {
    var body: some View {
        HStack(spacing: Tokens.space1) {
            Circle().fill(Tokens.tertiary).frame(width: 8, height: 8)
            Text("On this network")
                .font(.caption.weight(.semibold))
                .foregroundStyle(Tokens.onTertiaryContainer)
                .lineLimit(1)
        }
        .padding(.horizontal, Tokens.space2)
        .padding(.vertical, Tokens.space1)
        .background(Tokens.tertiaryContainer, in: Capsule())
    }
}

private struct BoardMenu: View {
    let receiver: RememberedReceiver
    let color: Color
    let onRename: () -> Void
    @EnvironmentObject private var model: AppModel

    var body: some View {
        Menu {
            Button { model.toggleFavorite(receiver) } label: {
                if receiver.favorite {
                    Label("Remove from favorites", systemImage: "star.slash")
                } else {
                    Label("Add to favorites", systemImage: "star")
                }
            }
            Button(action: onRename) { Label("Rename", systemImage: "pencil") }
            Button(role: .destructive) { model.forget(receiver) } label: { Label("Forget", systemImage: "trash") }
        } label: {
            Image(systemName: "ellipsis")
                .rotationEffect(.degrees(90))
                .font(.title3.weight(.semibold))
                .foregroundStyle(color)
                .frame(width: Tokens.targetSmall, height: Tokens.targetSmall)
                .contentShape(Rectangle())
        }
        .accessibilityLabel(Text("Options for \(receiver.displayName)"))
    }
}

/// While connecting and mirroring.
private struct SessionView: View {
    @EnvironmentObject private var model: AppModel

    var body: some View {
        VStack(spacing: Tokens.space4) {
            switch model.phase {
            case .pairing(let name):
                ConnectionStepperCard(boardName: name, activeStep: 1, onCancel: { model.dismiss() })
            case .pairingApproval(let name):
                ConnectionStepperCard(boardName: name, activeStep: 1, waitingApproval: true, onCancel: { model.dismiss() })
            case .ready(let receiver):
                ReadyCard(receiver: receiver)
            case .broadcast(let status):
                broadcast(status)
            case .idle, .ended:
                EmptyView()
            }
        }
    }

    @ViewBuilder private func broadcast(_ status: BroadcastStatus) -> some View {
        switch status.phase {
        case .connecting:
            ConnectionStepperCard(boardName: status.receiverName, activeStep: 0, search: status.search, onCancel: { model.stop() })
        case .waitingApproval:
            ConnectionStepperCard(boardName: status.receiverName, activeStep: 1, waitingApproval: true, onCancel: { model.stop() })
        case .starting:
            ConnectionStepperCard(boardName: status.receiverName, activeStep: 2, onCancel: { model.stop() })
        default:
            if let camera = model.camera {
                CameraPreview(layer: camera.preview)
                    .aspectRatio(Tokens.previewAspect, contentMode: .fit)
                    .clipShape(RoundedRectangle(cornerRadius: Tokens.radius))
                    .accessibilityLabel(Text("Camera preview"))
            }
            MirroringCard(status: status, camera: model.camera != nil)
            if let camera = model.camera, camera.canSwitch {
                Button {
                    model.switchCamera()
                } label: {
                    Label("Switch camera", systemImage: "arrow.triangle.2.circlepath.camera")
                }
                .buttonStyle(OutlineButtonStyle())
            }
            if status.paused {
                Button {
                    model.unpause()
                } label: {
                    Label("Resume", systemImage: "play.fill")
                }
                .buttonStyle(FilledButtonStyle())
            } else {
                Button {
                    model.pause()
                } label: {
                    Label("Pause", systemImage: "pause.fill")
                }
                .buttonStyle(TonalButtonStyle())
            }
            // The camera is mirrored instead of the screen then: nobody would see the whiteboard.
            if model.camera == nil {
                Button {
                    model.path.append(.whiteboard)
                } label: {
                    Label("Whiteboard", systemImage: "scribble.variable")
                }
                .buttonStyle(OutlineButtonStyle())
            }
            stopButton
            Button {
                model.path.append(.settings)
            } label: {
                Label("Settings", systemImage: "gearshape")
            }
            .buttonStyle(OutlineButtonStyle())
        }
    }

    private var stopButton: some View {
        Button {
            model.stop()
        } label: {
            Label("Stop mirroring", systemImage: "stop.fill")
        }
        .buttonStyle(FilledButtonStyle(destructive: true))
    }
}

/// Paired, and one tap from the system's prompt.
private struct ReadyCard: View {
    let receiver: RememberedReceiver
    @EnvironmentObject private var model: AppModel

    private var subtitle: String {
        BoardIdentity.subtitle(hosts: receiver.hosts, fingerprintOrPrefix: receiver.fingerprint,
                               rawName: receiver.name, nickname: receiver.nickname)
    }

    var body: some View {
        VStack(spacing: Tokens.space4) {
            VStack(spacing: Tokens.space3) {
                IconBadge(icon: .symbol(boardKindIcon(receiver.kind)))
                Text(verbatim: receiver.displayName)
                    .font(.title2.weight(.semibold))
                    .foregroundStyle(Tokens.onSurface)
                Text(verbatim: subtitle)
                    .font(.subheadline.monospaced())
                    .foregroundStyle(Tokens.onSurfaceVariant)
                Text("Tap the button, then choose Start Broadcast in the system window.")
                    .font(.body)
                    .multilineTextAlignment(.center)
                    .foregroundStyle(Tokens.onSurfaceVariant)
            }
            .padding(Tokens.space5)
            .frame(maxWidth: .infinity)
            .background(Tokens.surface, in: RoundedRectangle(cornerRadius: Tokens.radius))
            .overlay(RoundedRectangle(cornerRadius: Tokens.radius).stroke(Tokens.outlineVariant, lineWidth: 1))

            ZStack {
                Label("Start mirroring", systemImage: "play.fill")
                    .font(.title3.weight(.semibold))
                    .foregroundStyle(Tokens.onPrimary)
                    .frame(maxWidth: .infinity, minHeight: Tokens.targetLarge)
                    .background(Tokens.primary, in: RoundedRectangle(cornerRadius: Tokens.radius))
                BroadcastPicker()
                    .frame(maxWidth: .infinity, minHeight: Tokens.targetLarge)
                    .accessibilityLabel(Text("Start mirroring"))
            }
            Button {
                Task { await model.startCamera() }
            } label: {
                Label("Mirror the camera", systemImage: "camera.fill")
            }
            .buttonStyle(OutlineButtonStyle())
            .accessibilityHint(Text("Sends the camera instead of the screen, for showing books, notebooks and papers."))
            Text("Sends the camera instead of the screen, for showing books, notebooks and papers.")
                .font(.subheadline)
                .multilineTextAlignment(.center)
                .foregroundStyle(Tokens.onSurfaceVariant)
            Button("Cancel") { model.dismiss() }
                .buttonStyle(OutlineButtonStyle())
        }
    }
}

private struct MirroringCard: View {
    let status: BroadcastStatus
    let camera: Bool

    private var audioText: LocalizedStringKey {
        switch status.audio {
        case .on: return "Sound is playing on the board."
        case .offSetting: return "Sound is off (Settings)."
        case .offReceiver: return "Sound is off on the board; it plays on the tablet."
        case .unsupported: return "Sound cannot be shared between this tablet and board."
        case .failed: return "Sound could not be shared; video continues."
        case .offCamera: return "Sound is not sent in camera mode."
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: Tokens.space3) {
            HStack(spacing: Tokens.space3) {
                IconBadge(icon: "tv")
                Text("Mirroring to \(status.receiverName)")
                    .font(.title3.weight(.semibold))
                    .foregroundStyle(Tokens.onSurface)
                    .lineLimit(2)
                Spacer(minLength: 4)
                if !status.reconnecting && !status.paused {
                    LivePillBadge()
                }
            }
            if status.reconnecting {
                HStack(spacing: Tokens.space3) {
                    ProgressView()
                    Text("Reconnecting…")
                        .font(.body)
                        .foregroundStyle(Tokens.secondary)
                }
            } else if status.paused {
                Text(camera ? "Paused. The board keeps the last picture; the camera is not shared until you resume."
                            : "Paused. The board keeps the last picture; your screen is not shared until you resume.")
                    .font(.body)
                    .foregroundStyle(Tokens.secondary)
            } else if let stats = status.stats {
                QualityBadgeAndAlerts(stats: stats)
                StatGrid(stats: stats)
            }
            if !status.reconnecting {
                Text(audioText)
                    .font(.subheadline)
                    .foregroundStyle(status.audio == .on ? Tokens.onSurfaceVariant : Tokens.secondary)
            }
            Text(camera ? "Keep CastHop open: the camera stops if you leave the app." : "You can stop from the status bar or this screen.")
                .font(.subheadline)
                .foregroundStyle(Tokens.onSurfaceVariant)
        }
        .padding(Tokens.space4 + Tokens.space1)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Tokens.surface, in: RoundedRectangle(cornerRadius: Tokens.radius))
        .overlay(RoundedRectangle(cornerRadius: Tokens.radius).stroke(Tokens.outlineVariant, lineWidth: 1))
    }
}

/// Live connection quality indicator & weak-link banner (renders even before first latency sample arrives).
private struct QualityBadgeAndAlerts: View {
    let stats: BroadcastStats

    private var labelAndColor: (LocalizedStringKey, Color) {
        if stats.autoLowered { return ("Weak network: quality lowered automatically", Tokens.secondary) }
        switch stats.quality {
        case .poor: return ("Connection: poor", Tokens.error)
        case .fair: return ("Connection: fair", Tokens.secondary)
        case .good: return ("Connection: good", Tokens.tertiary)
        }
    }

    var body: some View {
        let (label, color) = labelAndColor
        Text(label)
            .font(.headline)
            .foregroundStyle(color)

        if stats.autoLowered || stats.quality == .poor {
            HStack(alignment: .top, spacing: Tokens.space2) {
                Image(systemName: "exclamationmark.triangle.fill")
                    .font(.subheadline)
                Text("Weak connection — video quality was lowered automatically to prevent freezes.")
                    .font(.subheadline)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .foregroundStyle(stats.quality == .poor ? Tokens.onErrorContainer : Tokens.onSecondaryContainer)
            .padding(Tokens.space3)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                stats.quality == .poor ? Tokens.errorContainer : Tokens.secondaryContainer,
                in: RoundedRectangle(cornerRadius: Tokens.radiusSmall)
            )
        }
    }
}

private struct StatGrid: View {
    let stats: BroadcastStats

    private func tile(_ label: LocalizedStringKey, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: Tokens.space1) {
            Text(label)
                .font(.caption)
                .foregroundStyle(Tokens.onSurfaceVariant)
            Text(verbatim: value)
                .font(.headline.monospacedDigit())
                .foregroundStyle(Tokens.onSurface)
        }
        .padding(Tokens.space3)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Tokens.surfaceContainer, in: RoundedRectangle(cornerRadius: Tokens.radiusSmall))
        .accessibilityElement(children: .combine)
    }

    var body: some View {
        VStack(spacing: Tokens.space2) {
            HStack(spacing: Tokens.space2) {
                tile("Latency", "\(stats.latencyMs.map(String.init) ?? "–") ms")
                tile("Ping", "\(stats.rttMs.map(String.init) ?? "–") ms")
            }
            HStack(spacing: Tokens.space2) {
                tile("Loss", String(format: "%.1f%%", stats.lossPercent))
                tile("Data rate", String(format: "%.1f Mbps", Double(stats.bitrateBps) / 1_000_000))
            }
            tile("Resolution", "\(stats.width)×\(stats.height)")
        }
    }
}
