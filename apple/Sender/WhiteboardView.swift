import CastHopSender
import PhotosUI
import SwiftUI

/// Whiteboards on the tablet: the list, or the open one. It reaches the board through the usual screen mirroring.
struct WhiteboardView: View {
    @StateObject private var model = WhiteboardModel()
    @Environment(\.scenePhase) private var scenePhase
    @State private var pickingPdf = false
    @State private var pickingPhoto = false
    @State private var photo: PhotosPickerItem?

    var body: some View {
        Group {
            if let board = model.board {
                WhiteboardEditor(model: model, board: board, onPdf: { pickingPdf = true }, onPhoto: { pickingPhoto = true })
            } else {
                WhiteboardList(model: model, onPdf: { pickingPdf = true }, onPhoto: { pickingPhoto = true })
            }
        }
        .fileImporter(isPresented: $pickingPdf, allowedContentTypes: [.pdf]) { result in
            if case .success(let url) = result { model.importPdf(url) }
        }
        .photosPicker(isPresented: $pickingPhoto, selection: $photo, matching: .images)
        .onChange(of: photo) { _, item in
            guard let item else { return }
            photo = nil
            model.importPhoto { try await item.loadTransferable(type: Data.self) }
        }
        .sheet(item: $model.shared) { ShareSheet(url: $0.url) }
        .overlay { if let work = model.work { WorkCard(work: work, onCancel: model.cancelWork) } }
        .alert(model.problem.map { Text($0) } ?? Text(verbatim: ""),
               isPresented: Binding(get: { model.problem != nil }, set: { if !$0 { model.problem = nil } })) {
            Button("OK") {}
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .background { model.enteredBackground() }
        }
    }
}

private struct ShareSheet: UIViewControllerRepresentable {
    let url: URL

    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: [url], applicationActivities: nil)
    }

    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}

private struct WorkCard: View {
    let work: WhiteboardModel.Work
    let onCancel: () -> Void

    var body: some View {
        ZStack {
            Color.black.opacity(0.35).ignoresSafeArea()
            VStack(spacing: Tokens.space4) {
                Text(work.label).font(.headline).foregroundStyle(Tokens.onSurface)
                if work.total > 0 {
                    ProgressView(value: Double(work.done), total: Double(work.total))
                    Button("Cancel", action: onCancel).buttonStyle(OutlineButtonStyle())
                } else {
                    ProgressView()
                }
            }
            .padding(Tokens.space5)
            .frame(maxWidth: 320)
            .background(Tokens.surface, in: RoundedRectangle(cornerRadius: Tokens.radius))
            .padding(Tokens.space5)
        }
        .accessibilityAddTraits(.isModal)
    }
}

// MARK: - List

private struct WhiteboardList: View {
    @ObservedObject var model: WhiteboardModel
    let onPdf: () -> Void
    let onPhoto: () -> Void
    @State private var deleting: Whiteboard?

    var body: some View {
        SubScreen(title: "Whiteboard", maxWidth: 1120) {
            Button(action: model.createBlank) { Label("New whiteboard", systemImage: "plus") }
                .buttonStyle(FilledButtonStyle())
            HStack(spacing: Tokens.space3) {
                Button(action: onPdf) { Label("Open PDF", systemImage: "doc.richtext") }
                Button(action: onPhoto) { Label("Open picture", systemImage: "photo") }
            }
            .buttonStyle(OutlineButtonStyle())
            if let boards = model.boards {
                if boards.isEmpty {
                    Text("What you write is kept here, on this device only.")
                        .font(.body)
                        .foregroundStyle(Tokens.onSurfaceVariant)
                        .multilineTextAlignment(.center)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, Tokens.space5)
                }
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 220), spacing: Tokens.space4)], spacing: Tokens.space4) {
                    ForEach(boards) { board in
                        WhiteboardCard(board: board, thumbnail: model.thumbnail(board), onOpen: { model.open(board.id) },
                                       onDelete: { deleting = board })
                    }
                }
            } else {
                ProgressView().frame(maxWidth: .infinity).padding(Tokens.space5)
            }
        }
        .alert("Delete “\(deleting?.title ?? "")”?", isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }),
               presenting: deleting) { board in
            Button("Delete", role: .destructive) { model.delete(board.id) }
            Button("Cancel", role: .cancel) {}
        } message: { _ in
            Text("This cannot be undone.")
        }
    }
}

private struct WhiteboardCard: View {
    let board: Whiteboard
    let thumbnail: URL
    let onOpen: () -> Void
    let onDelete: () -> Void
    @State private var picture: UIImage?

    var body: some View {
        VStack(spacing: 0) {
            Button(action: onOpen) {
                // Paper is white in the dark mode too.
                Color.white
                    .aspectRatio(16 / 9, contentMode: .fit)
                    .overlay { if let picture { Image(uiImage: picture).resizable().scaledToFit() } }
            }
            .buttonStyle(.plain)
            .accessibilityHidden(true)
            Divider().overlay(Tokens.outlineVariant)
            HStack(spacing: 0) {
                Button(action: onOpen) {
                    VStack(alignment: .leading, spacing: Tokens.space1) {
                        Text(verbatim: board.title).font(.headline).foregroundStyle(Tokens.onSurface)
                        HStack(spacing: Tokens.space1) {
                            Text("\(board.pages.count) pages")
                            Text(verbatim: "·")
                            Text(board.modified, format: .dateTime.day().month().year())
                        }
                        .font(.subheadline)
                        .foregroundStyle(Tokens.onSurfaceVariant)
                    }
                    .lineLimit(1)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityElement(children: .combine)
                Button(action: onDelete) {
                    Image(systemName: "trash")
                        .foregroundStyle(Tokens.onSurfaceVariant)
                        .frame(width: Tokens.targetSmall, height: Tokens.targetSmall)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(Text("Delete \(board.title)"))
            }
            .padding(.leading, Tokens.space4)
            .padding(.vertical, Tokens.space2)
        }
        .background(Tokens.surface)
        .clipShape(RoundedRectangle(cornerRadius: Tokens.radius))
        .overlay(RoundedRectangle(cornerRadius: Tokens.radius).stroke(Tokens.outlineVariant, lineWidth: 1))
        .task(id: board.modified) {
            let file = thumbnail
            picture = await Task.detached { (try? Data(contentsOf: file)).flatMap(UIImage.init(data:)) }.value
        }
    }
}

// MARK: - Editor

private struct WhiteboardEditor: View {
    @ObservedObject var model: WhiteboardModel
    let board: Whiteboard
    let onPdf: () -> Void
    let onPhoto: () -> Void
    @State private var choosingPage = false
    @State private var deletingPage = false

    /// Tools, pages and menu side by side.
    private static let oneRowWidth: CGFloat = 960

    private var page: WhiteboardPage { board.pages[board.currentPage] }

    var body: some View {
        GeometryReader { space in
            let oneRow = space.size.width >= Self.oneRowWidth
            VStack(spacing: 0) {
                HStack(spacing: 0) {
                    BarButton("Back", icon: "chevron.left", action: model.close)
                    ScrollView(.horizontal) {
                        HStack(spacing: 0) { ToolButtons(tools: $model.tools) }.padding(.horizontal, Tokens.space1)
                    }
                    .scrollIndicators(.hidden)
                    if oneRow {
                        undoButtons
                        BarDivider()
                        pageButtons
                    }
                    menu
                }
                .frame(height: Tokens.targetMedium)
                WhiteboardCanvas(page: page, ink: model.ink, background: model.backgrounds[page.id], detail: model.detail,
                                 tool: model.tools.pencilKit, penOnly: model.penOnly, model: model, changes: model.changes)
                    .accessibilityLabel(pageText(board.currentPage))
                if !oneRow {
                    HStack(spacing: 0) {
                        undoButtons
                        Spacer(minLength: 0)
                        pageButtons
                    }
                    .frame(height: Tokens.targetMedium)
                }
            }
        }
        .background(Tokens.background.ignoresSafeArea())
        // Its place belongs to the page, and its back swipe would start under the pen.
        .toolbar(.hidden, for: .navigationBar)
        .defersSystemGestures(on: .all)
        .persistentSystemOverlays(.hidden)
        .sheet(isPresented: $choosingPage) {
            PageChooser(board: board, title: pageText, onPage: model.goTo)
        }
        .alert("Delete page \(board.currentPage + 1)?", isPresented: $deletingPage) {
            Button("Delete", role: .destructive, action: model.deletePage)
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("This cannot be undone.")
        }
    }

    private func pageText(_ index: Int) -> Text { Text("Page \(index + 1) of \(board.pages.count)") }

    @ViewBuilder private var undoButtons: some View {
        BarButton("Undo", icon: "arrow.uturn.backward", enabled: model.ink?.canUndo == true, action: model.undo)
            .keyboardShortcut("z", modifiers: .command)
        BarButton("Redo", icon: "arrow.uturn.forward", enabled: model.ink?.canRedo == true, action: model.redo)
            .keyboardShortcut("z", modifiers: [.command, .shift])
    }

    @ViewBuilder private var pageButtons: some View {
        let at = board.currentPage
        BarButton("Previous page", icon: "chevron.backward", enabled: at > 0) { model.goTo(at - 1) }
        Button { choosingPage = true } label: {
            Text(verbatim: "\(at + 1) / \(board.pages.count)")
                .font(.headline.monospacedDigit())
                .lineLimit(1)
                .fixedSize()
                .padding(.horizontal, Tokens.space2)
                .frame(minHeight: Tokens.targetSmall)
                .contentShape(Rectangle())
        }
        .disabled(board.pages.count < 2)
        .accessibilityLabel(pageText(at))
        BarButton("Next page", icon: "chevron.forward", enabled: at < board.pages.count - 1) { model.goTo(at + 1) }
        BarButton("Add page", icon: "doc.badge.plus", action: model.addPage)
    }

    private var menu: some View {
        Menu {
            Section {
                Button(action: onPdf) { Label("Add PDF", systemImage: "doc.richtext") }
                Button(action: onPhoto) { Label("Add picture", systemImage: "photo") }
                Button(action: model.share) { Label("Share as PDF", systemImage: "square.and.arrow.up") }
            }
            Section {
                Button(action: model.clearPage) { Label("Clear page", systemImage: "eraser.line.dashed") }
                    .disabled(model.ink?.drawing.strokes.isEmpty != false)
                Button(role: .destructive) { deletingPage = true } label: { Label("Delete page", systemImage: "trash") }
                    .disabled(board.pages.count < 2)
            }
            Section {
                Toggle(isOn: $model.penOnly) { Label("Write with the pen only", systemImage: "applepencil") }
            }
        } label: {
            BarIcon(icon: "ellipsis.circle")
        }
        .accessibilityLabel(Text("More options"))
    }
}

private struct BarIcon: View {
    let icon: String

    var body: some View {
        Image(systemName: icon)
            .font(.title3.weight(.semibold))
            .frame(width: Tokens.targetSmall, height: Tokens.targetSmall)
            .contentShape(Rectangle())
    }
}

private struct BarButton: View {
    let label: LocalizedStringKey
    let icon: String
    var enabled = true
    let action: () -> Void

    init(_ label: LocalizedStringKey, icon: String, enabled: Bool = true, action: @escaping () -> Void) {
        self.label = label
        self.icon = icon
        self.enabled = enabled
        self.action = action
    }

    var body: some View {
        Button(action: action) { BarIcon(icon: icon) }
            .disabled(!enabled)
            .accessibilityLabel(Text(label))
    }
}

private struct BarDivider: View {
    var body: some View {
        Rectangle().fill(Tokens.outlineVariant).frame(width: 1, height: 32).padding(.horizontal, Tokens.space2)
    }
}

private struct ToolButtons: View {
    @Binding var tools: ToolChoice

    private static let tools: [(ToolChoice.Tool, LocalizedStringKey, String)] = [
        (.pen, "Pen", "pencil.tip"), (.highlighter, "Highlighter", "highlighter"), (.eraser, "Eraser", "eraser"),
    ]
    private static let penColors: [LocalizedStringKey] = ["Red", "Blue", "Green", "Black"]
    private static let markerColors: [LocalizedStringKey] = ["Yellow", "Green", "Pink", "Blue"]
    private static let widths: [LocalizedStringKey] = ["Thin", "Medium", "Thick"]

    var body: some View {
        ForEach(Self.tools, id: \.0) { tool, label, icon in
            Choice(label, selected: tools.tool == tool) { tools.tool = tool } content: {
                Image(systemName: icon).font(.title3.weight(.semibold))
            }
        }
        if tools.tool != .eraser {
            BarDivider()
            let names = tools.tool == .highlighter ? Self.markerColors : Self.penColors
            ForEach(tools.colors.indices, id: \.self) { index in
                Choice(names[index], selected: tools.color == index) { tools.color = index } content: {
                    Circle().fill(Color(UIColor(hex: tools.colors[index])))
                        .overlay(Circle().stroke(Tokens.outline, lineWidth: 1))
                        .frame(width: 26, height: 26)
                }
            }
        }
        BarDivider()
        ForEach(Self.widths.indices, id: \.self) { index in
            Choice(Self.widths[index], selected: tools.width == index) { tools.width = index } content: {
                Circle().fill(Tokens.onSurface).frame(width: CGFloat(7 + 6 * index), height: CGFloat(7 + 6 * index))
            }
        }
    }
}

/// One of several: a ring and a tint show the chosen one, not the colour alone.
private struct Choice<Content: View>: View {
    let label: LocalizedStringKey
    let selected: Bool
    let action: () -> Void
    let content: Content

    init(_ label: LocalizedStringKey, selected: Bool, action: @escaping () -> Void, @ViewBuilder content: () -> Content) {
        self.label = label
        self.selected = selected
        self.action = action
        self.content = content()
    }

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: Tokens.radiusSmall)
        Button(action: action) {
            content
                .foregroundStyle(Tokens.onSurface)
                .frame(width: 42, height: 42)
                .background(selected ? Tokens.primaryContainer : .clear, in: shape)
                .overlay(shape.stroke(selected ? Tokens.primary : .clear, lineWidth: 2))
                .frame(width: Tokens.targetSmall, height: Tokens.targetSmall)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Text(label))
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

private struct PageChooser: View {
    let board: Whiteboard
    let title: (Int) -> Text
    let onPage: (Int) -> Void
    @State private var value: Double
    @Environment(\.dismiss) private var dismiss

    init(board: Whiteboard, title: @escaping (Int) -> Text, onPage: @escaping (Int) -> Void) {
        self.board = board
        self.title = title
        self.onPage = onPage
        _value = State(initialValue: Double(board.currentPage))
    }

    var body: some View {
        VStack(spacing: Tokens.space4) {
            title(Int(value)).font(.title3.weight(.semibold).monospacedDigit())
            Slider(value: $value, in: 0...Double(max(board.pages.count - 1, 1)), step: 1) { title(Int(value)) }
            Button("Go") {
                onPage(Int(value))
                dismiss()
            }
            .buttonStyle(FilledButtonStyle())
        }
        .padding(Tokens.space5)
        .presentationDetents([.height(240)])
    }
}
