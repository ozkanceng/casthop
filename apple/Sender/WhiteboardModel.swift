import CastHopSender
import PencilKit
import SwiftUI

/// The lines of a page and the way back. The app keeps them itself: the undo of PencilKit forgets a page once another
/// one is shown.
@MainActor
final class PageInk {
    private static let maxSteps = 100

    private(set) var drawing: PKDrawing
    private var undone: [PKDrawing] = []
    private var done: [PKDrawing] = []
    /// PencilKit may report one wipe of the eraser in several parts.
    private var stepOpen = false

    init(_ drawing: PKDrawing) { self.drawing = drawing }

    var canUndo: Bool { !done.isEmpty }
    var canRedo: Bool { !undone.isEmpty }
    var edited: Bool { canUndo || canRedo }

    func beginStep() { stepOpen = false }

    func change(_ new: PKDrawing) {
        if !stepOpen {
            done.append(drawing)
            if done.count > Self.maxSteps { done.removeFirst() }
            stepOpen = true
        }
        undone = []
        drawing = new
    }

    func undo() {
        guard let last = done.popLast() else { return }
        undone.append(drawing)
        drawing = last
        stepOpen = false
    }

    func redo() {
        guard let next = undone.popLast() else { return }
        done.append(drawing)
        drawing = next
        stepOpen = false
    }

    func clear() {
        guard !drawing.strokes.isEmpty else { return }
        stepOpen = false
        change(PKDrawing())
        stepOpen = false
    }
}

/// The visible part of a PDF page in the pixels of the screen: sharp while zoomed in. `part` is in page units.
struct PageDetail {
    let page: Int
    let image: UIImage
    let part: CGRect
}

/// The chosen tool and what each tool draws with.
struct ToolChoice: Codable, Equatable {
    enum Tool: String, Codable, CaseIterable { case pen, highlighter, eraser }

    // The colours of the pen on the board (receiver/src/qml/Theme.qml).
    static let penColors: [UInt32] = [0xE02424, 0x1259C3, 0x12803C, 0x111111]
    static let markerColors: [UInt32] = [0xFFE100, 0x6BEB34, 0xFF66B3, 0x39C5FF]
    // In page units, as on Android. PencilKit's eraser is 80 wide at most.
    private static let widths: [Tool: [Double]] = [.pen: [3.6, 6.75, 12.6], .highlighter: [20, 32, 50], .eraser: [24, 48, 80]]

    var tool = Tool.pen
    private var penColor = 3
    private var markerColor = 0
    private var penWidth = 1
    private var markerWidth = 1
    private var eraserWidth = 1

    var colors: [UInt32] { tool == .highlighter ? Self.markerColors : Self.penColors }

    var color: Int {
        get { min(max(tool == .highlighter ? markerColor : penColor, 0), 3) }
        set { if tool == .highlighter { markerColor = newValue } else { penColor = newValue } }
    }

    var width: Int {
        get {
            let index = switch tool {
            case .pen: penWidth
            case .highlighter: markerWidth
            case .eraser: eraserWidth
            }
            return min(max(index, 0), 2)
        }
        set {
            switch tool {
            case .pen: penWidth = newValue
            case .highlighter: markerWidth = newValue
            case .eraser: eraserWidth = newValue
            }
        }
    }

    var pencilKit: PKTool {
        let width = Self.widths[tool]![self.width]
        return switch tool {
        case .pen: PKInkingTool(.pen, color: UIColor(hex: colors[color]), width: width)
        // PencilKit lays the marker over the page: printed text must stay readable below it.
        case .highlighter: PKInkingTool(.marker, color: UIColor(hex: colors[color]).withAlphaComponent(0.5), width: width)
        case .eraser: PKEraserTool(.fixedWidthBitmap, width: width)
        }
    }
}

extension UIColor {
    convenience init(hex: UInt32) {
        self.init(red: CGFloat(hex >> 16 & 0xFF) / 255, green: CGFloat(hex >> 8 & 0xFF) / 255, blue: CGFloat(hex & 0xFF) / 255, alpha: 1)
    }
}

/// The whiteboards on this device and the open one. Every change is written at once, so a killed app loses nothing that
/// was finished. All files are written by one queue, in order; pictures are drawn by another one.
@MainActor
final class WhiteboardModel: ObservableObject {
    /// Something that takes a while. `total` is 0 if its length is not known.
    struct Work: Equatable {
        let label: LocalizedStringKey
        var done = 0
        var total = 0
    }

    struct SharedFile: Identifiable {
        let url: URL
        var id: URL { url }
    }

    /// Newest first; nil until they are read.
    @Published private(set) var boards: [Whiteboard]?
    @Published private(set) var board: Whiteboard?
    /// The lines of the open page; nil until they are read.
    @Published private(set) var ink: PageInk?
    /// Grows with every change of the lines, which are not observable themselves.
    @Published private(set) var changes = 0
    /// The page shown and its neighbours, no more: a long PDF must not fill the memory.
    @Published private(set) var backgrounds: [Int: UIImage] = [:]
    @Published private(set) var detail: PageDetail?
    @Published private(set) var work: Work?
    @Published var problem: LocalizedStringKey?
    @Published var shared: SharedFile?
    @Published var tools: ToolChoice {
        didSet {
            if tools.tool != oldValue.tool { previousTool = oldValue.tool }
            if let data = try? JSONEncoder().encode(tools) { UserDefaults.standard.set(data, forKey: Self.toolsKey) }
        }
    }
    @Published var penOnly: Bool {
        didSet { UserDefaults.standard.set(penOnly, forKey: Self.penOnlyKey) }
    }

    private static let toolsKey = "whiteboard.tools"
    private static let penOnlyKey = "whiteboard.penOnly"
    private static let maxBackground = 3000.0

    private let store: WhiteboardStore
    private let files = DispatchQueue(label: "whiteboard.files", qos: .userInitiated)
    private let drawing = DispatchQueue(label: "whiteboard.pictures", qos: .userInitiated)
    private var pictures: WhiteboardPictures?
    private var inks: [Int: PageInk] = [:]
    private let unsaved = Unsaved()
    private var viewLongSide = CGSize.zero
    private var pixels = 1.0
    private var backgroundTask: Task<Void, Never>?
    private var detailTask: Task<Void, Never>?
    private var workTask: Task<Void, Never>?
    private var previousTool = ToolChoice.Tool.pen

    init() {
        var root = URL.applicationSupportDirectory.appendingPathComponent("Whiteboards", isDirectory: true)
        store = WhiteboardStore(root: root)
        tools = UserDefaults.standard.data(forKey: Self.toolsKey)
            .flatMap { try? JSONDecoder().decode(ToolChoice.self, from: $0) } ?? ToolChoice()
        penOnly = UserDefaults.standard.bool(forKey: Self.penOnlyKey)
        do {
            // What is written stays on this device: not in the backup either.
            try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            try root.setResourceValues(values)
        } catch {
            problem = Self.saveProblem
        }
        refresh()
    }

    nonisolated private static var saveProblem: LocalizedStringKey {
        "Could not save. Check that the device has free space; it is tried again with the next line."
    }
    nonisolated private static var openProblem: LocalizedStringKey {
        "This page or document could not be opened."
    }

    func thumbnail(_ board: Whiteboard) -> URL { store.thumbnail(board.id) }

    private func refresh() {
        let store = store
        let first = boards == nil
        Task {
            boards = await files.run {
                if first { try? store.removeUnfinished() }
                return store.list()
            }
        }
    }

    // MARK: Whiteboards

    func createBlank() {
        let date = Date.now.formatted(date: .numeric, time: .shortened)
        let board = Whiteboard(id: UUID().uuidString, title: date, modified: .now, pages: [WhiteboardPage(id: 1)])
        let store = store
        Task {
            do {
                try await files.run { try store.save(board) }
                start(board)
            } catch {
                problem = Self.saveProblem
            }
        }
    }

    func open(_ id: String) {
        let store = store
        Task {
            do {
                start(try await files.run {
                    let board = try store.load(id)
                    try store.removeUnused(board)
                    return board
                })
            } catch {
                problem = Self.openProblem
            }
        }
    }

    private func start(_ opened: Whiteboard) {
        release()
        pictures = WhiteboardPictures(folder: store.folder(opened.id))
        board = opened
        showPage()
    }

    /// Back to the list.
    func close() {
        save()
        release()
        board = nil
        refresh()
    }

    private func release() {
        backgroundTask?.cancel()
        detailTask?.cancel()
        pictures = nil
        inks = [:]
        ink = nil
        backgrounds = [:]
        detail = nil
    }

    func delete(_ id: String) {
        let store = store
        Task {
            do {
                try await files.run { try store.delete(id) }
            } catch {
                problem = "The document could not be deleted completely."
            }
            refresh()
        }
    }

    // MARK: Pages

    func goTo(_ index: Int) {
        guard var next = board, index != next.currentPage, next.pages.indices.contains(index) else { return }
        next.currentPage = index
        change(next)
    }

    func addPage() {
        guard let board else { return }
        insert([WhiteboardPage(id: board.nextPageId)])
    }

    func deletePage() {
        guard var next = board, next.pages.count > 1 else { return }
        let page = next.pages.remove(at: next.currentPage)
        next.currentPage = min(next.currentPage, next.pages.count - 1)
        inks[page.id] = nil
        unsaved.remove(.init(board: next.id, page: page.id))
        change(next)
        // Its number may be given to a new page. The list without it is saved first.
        let store = store, id = next.id
        files.async { [weak self] in
            do { try store.deleteInk(id, page: page.id) } catch { self?.report(Self.saveProblem) }
        }
    }

    private func insert(_ pages: [WhiteboardPage]) {
        guard var next = board else { return }
        next.pages.insert(contentsOf: pages, at: next.currentPage + 1)
        next.currentPage += 1
        change(next)
    }

    private func change(_ next: Whiteboard) {
        var next = next
        next.modified = .now
        board = next
        let store = store
        files.async { [weak self] in
            do { try store.save(next) } catch { self?.report(Self.saveProblem) }
        }
        showPage()
    }

    nonisolated private func report(_ text: LocalizedStringKey) {
        Task { @MainActor in problem = text }
    }

    private func showPage() {
        guard let board else { return }
        let page = board.pages[board.currentPage]
        detailTask?.cancel()
        detail = nil
        ink = inks[page.id]
        changes += 1
        if ink == nil {
            let store = store
            Task {
                do {
                    let drawing = try await files.run { try Self.loadInk(store, board.id, page.id) }
                    guard let now = self.board, now.id == board.id else { return }
                    let loaded = inks[page.id] ?? PageInk(drawing)
                    inks[page.id] = loaded
                    if now.pages[now.currentPage].id == page.id {
                        ink = loaded
                        changes += 1
                    }
                } catch {
                    problem = Self.openProblem
                }
            }
        }
        loadBackgrounds()
    }

    nonisolated private static func loadInk(_ store: WhiteboardStore, _ id: String, _ page: Int) throws -> PKDrawing {
        guard let data = try store.loadInk(id, page: page) else { return PKDrawing() }
        do {
            return try PKDrawing(data: data)
        } catch {
            try store.setInkAside(id, page: page)
            return PKDrawing()
        }
    }

    // MARK: Lines

    func inkChanged(_ ink: PageInk) {
        // The page may have been turned while the line was finished.
        guard let board, let page = inks.first(where: { $0.value === ink })?.key else { return }
        changes += 1
        unsaved.set(ink.drawing, for: .init(board: board.id, page: page))
        writeInk()
    }

    func undo() { edit { $0.undo() } }
    func redo() { edit { $0.redo() } }
    func clearPage() { edit { $0.clear() } }

    private func edit(_ action: (PageInk) -> Void) {
        guard let ink else { return }
        action(ink)
        inkChanged(ink)
    }

    /// Several quick changes of a page are written once.
    private func writeInk() {
        let store = store, unsaved = unsaved
        files.async { [weak self] in
            while let (key, drawing) = unsaved.next() {
                do {
                    try store.saveInk(drawing.dataRepresentation(), key.board, page: key.page)
                } catch {
                    // Tried again with the next change, unless there is a newer one already.
                    unsaved.putBack(drawing, for: key)
                    self?.report(Self.saveProblem)
                    return
                }
            }
        }
    }

    /// The app goes to the background or the whiteboard is closed: the place in the list and its picture.
    func save(then done: @escaping @Sendable () -> Void = {}) {
        guard var next = board, let ink = inks[next.pages[next.currentPage].id] else { return done() }
        writeInk()
        let page = next.pages[next.currentPage]
        let background = backgrounds[page.id]
        if inks.values.contains(where: \.edited) {
            next.modified = .now
            board = next
        }
        let store = store, drawing = ink.drawing
        files.async { [weak self, next] in
            do {
                try store.save(next)
                // An imported page whose picture is not there yet would look empty in the list.
                if page.source == nil || background != nil {
                    try WhiteboardStore.write(WhiteboardPictures.thumbnail(page, background: background, drawing: drawing),
                                              to: store.thumbnail(next.id))
                }
            } catch {
                self?.report(Self.saveProblem)
            }
            done()
        }
    }

    /// The system lets a hidden app finish what it says it is doing.
    func enteredBackground() {
        var id = UIBackgroundTaskIdentifier.invalid
        let end: @Sendable () -> Void = {
            Task { @MainActor in
                UIApplication.shared.endBackgroundTask(id)
                id = .invalid
            }
        }
        id = UIApplication.shared.beginBackgroundTask(expirationHandler: end)
        save(then: end)
    }

    // MARK: Pictures of the pages

    func viewSize(_ size: CGSize, pixels: Double) {
        guard size != viewLongSide || pixels != self.pixels else { return }
        viewLongSide = size
        self.pixels = pixels
        // Called while the view is being laid out: what it shows changes afterwards.
        Task {
            backgrounds = [:]
            loadBackgrounds()
        }
    }

    private func loadBackgrounds() {
        backgroundTask?.cancel()
        guard let board, let pictures, viewLongSide.width > 0, viewLongSide.height > 0 else { return }
        let at = board.currentPage
        let wanted = [at, at + 1, at - 1].filter(board.pages.indices.contains).map { board.pages[$0] }.filter { $0.source != nil }
        backgrounds = backgrounds.filter { id, _ in wanted.contains { $0.id == id } }
        backgroundTask = Task {
            for page in wanted where backgrounds[page.id] == nil {
                let fit = min(viewLongSide.width / page.width, viewLongSide.height / page.height) * pixels
                let scale = min(fit, Self.maxBackground / WhiteboardPage.longSide)
                do {
                    let image = try await drawing.run {
                        defer { pictures.forget() }
                        return try autoreleasepool { try pictures.background(page, scale: scale) }
                    }
                    if Task.isCancelled { return }
                    backgrounds[page.id] = image
                } catch {
                    if !Task.isCancelled { problem = Self.openProblem }
                }
            }
        }
    }

    /// The page came to rest. A zoomed PDF is drawn again in the pixels of the screen.
    func settled(page id: Int, part: CGRect, scale: Double, zoomed: Bool) {
        detailTask?.cancel()
        guard let page = board?.pages.first(where: { $0.id == id }), let pictures else { return }
        guard zoomed, page.isPdf, !part.isEmpty else {
            if detail != nil { detail = nil }
            return
        }
        let pixels = pixels
        detailTask = Task {
            let image = try? await drawing.run { try autoreleasepool { try pictures.background(page, part: part, scale: scale * pixels) } }
            // Without it the page is only less sharp.
            if !Task.isCancelled, let image { detail = PageDetail(page: id, image: image, part: part) }
        }
    }

    // MARK: PDF and photos

    func importPdf(_ url: URL) {
        let title = url.deletingPathExtension().lastPathComponent
        importPages(title: title) { try $0.importPdf(url, firstId: $1) }
    }

    func importPhoto(_ load: @escaping () async throws -> Data?) {
        importPages(title: String(localized: "Whiteboard"), load: load) { pictures, id, data in
            guard let data else { throw WhiteboardError.unreadable }
            return [try pictures.importPhoto(data, id: id)]
        }
    }

    private func importPages(title: String, read: @escaping @Sendable (WhiteboardPictures, Int) throws -> [WhiteboardPage]) {
        importPages(title: title, load: { nil }) { pictures, id, _ in try read(pictures, id) }
    }

    /// Into the open whiteboard after the page shown, or as a new one.
    private func importPages(title: String, load: @escaping () async throws -> Data?,
                             read: @escaping @Sendable (WhiteboardPictures, Int, Data?) throws -> [WhiteboardPage]) {
        guard work == nil else { return }
        let current = board
        let id = current?.id ?? UUID().uuidString
        let pictures = pictures ?? WhiteboardPictures(folder: store.folder(id))
        let store = store
        work = Work(label: "Opening…")
        workTask = Task {
            defer { work = nil }
            do {
                let data = try await load()
                let pages = try await drawing.run { try autoreleasepool { try read(pictures, current?.nextPageId ?? 1, data) } }
                if current != nil {
                    if board?.id == id { insert(pages) }
                } else {
                    let created = Whiteboard(id: id, title: title, modified: .now, pages: pages)
                    try await files.run { try store.save(created) }
                    start(created)
                }
            } catch WhiteboardError.locked {
                problem = "This PDF is protected with a password. Open a copy without one."
            } catch {
                problem = "The file could not be opened. It may be damaged, or the device may be out of space."
            }
        }
    }

    func share() {
        guard let board, let pictures, work == nil else { return }
        // Lines that are open now; the other pages are read from their files.
        let open = inks.mapValues(\.drawing)
        let total = board.pages.count
        let store = store, files = files
        work = Work(label: "Preparing the PDF…", total: total)
        workTask = Task {
            defer { work = nil }
            let stop = Flag()
            let folder = URL.cachesDirectory.appendingPathComponent("Shared", isDirectory: true)
            let file = folder.appendingPathComponent(WhiteboardStore.fileName(board.title))
            do {
                try await withTaskCancellationHandler {
                    try await drawing.run { [weak self] in
                        let manager = FileManager.default
                        if manager.fileExists(atPath: folder.path) { try manager.removeItem(at: folder) }
                        try manager.createDirectory(at: folder, withIntermediateDirectories: true)
                        try pictures.writePdf(board.pages, to: file) { page in
                            try open[page.id] ?? files.sync { try Self.loadInk(store, board.id, page.id) }
                        } progress: { done in
                            Task { @MainActor in if self?.work != nil { self?.work?.done = done } }
                            return !stop.isSet
                        }
                    }
                } onCancel: { stop.set() }
                if !stop.isSet { shared = SharedFile(url: file) }
            } catch {
                problem = "The PDF could not be prepared. Check that the device has free space."
            }
        }
    }

    func cancelWork() { workTask?.cancel() }

    // MARK: Tools

    /// Whoever has a Pencil writes with it: the hand is ignored from now on, unless the teacher decided otherwise.
    func pencilUsed() {
        if !penOnly && UserDefaults.standard.object(forKey: Self.penOnlyKey) == nil { penOnly = true }
    }

    /// The double tap on the Pencil.
    func toggleEraser() {
        tools.tool = tools.tool == .eraser ? (previousTool == .eraser ? .pen : previousTool) : .eraser
    }
}

/// Lines waiting to be written, the newest of each page.
private final class Unsaved: @unchecked Sendable {
    struct Key: Hashable { let board: String, page: Int }

    private let lock = NSLock()
    private var waiting: [Key: PKDrawing] = [:]

    func set(_ drawing: PKDrawing, for key: Key) { lock.withLock { waiting[key] = drawing } }
    func putBack(_ drawing: PKDrawing, for key: Key) { lock.withLock { if waiting[key] == nil { waiting[key] = drawing } } }
    func remove(_ key: Key) { lock.withLock { waiting[key] = nil } }
    func next() -> (Key, PKDrawing)? { lock.withLock { waiting.popFirst().map { ($0.key, $0.value) } } }
}

private final class Flag: @unchecked Sendable {
    private let lock = NSLock()
    private var value = false

    var isSet: Bool { lock.withLock { value } }
    func set() { lock.withLock { value = true } }
}

private extension DispatchQueue {
    /// Runs on this queue, in order with everything else on it.
    func run<T>(_ body: @escaping () throws -> T) async throws -> T {
        try await withCheckedThrowingContinuation { continuation in
            async { continuation.resume(with: Result { try body() }) }
        }
    }

    func run<T>(_ body: @escaping () -> T) async -> T {
        await withCheckedContinuation { continuation in
            async { continuation.resume(returning: body()) }
        }
    }
}
