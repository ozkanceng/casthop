import Foundation

/// A page of a whiteboard. The longer side is always `longSide` units, whatever its background was made of.
public struct WhiteboardPage: Codable, Hashable, Identifiable, Sendable {
    public static let longSide = 1600.0

    public let id: Int
    public let width: Double
    public let height: Double
    /// File of the PDF or photo behind the lines; nil for an empty page.
    public let source: String?
    /// Page in the PDF, from 0.
    public let sourcePage: Int

    public init(id: Int, width: Double = longSide, height: Double = longSide * 9 / 16, source: String? = nil, sourcePage: Int = 0) {
        self.id = id
        self.width = width
        self.height = height
        self.source = source
        self.sourcePage = sourcePage
    }

    /// A page with the shape of its background. Extreme shapes are cut to 1:20, so that a page can always be shown.
    public static func shaped(id: Int, width: Double, height: Double, source: String, sourcePage: Int = 0) -> WhiteboardPage {
        let w = max(width, 1), h = max(height, 1), long = max(w, h)
        return WhiteboardPage(id: id, width: max(w / long, 0.05) * longSide, height: max(h / long, 0.05) * longSide,
                              source: source, sourcePage: sourcePage)
    }

    public var isPdf: Bool { source?.hasSuffix(".pdf") == true }
}

public struct Whiteboard: Codable, Hashable, Identifiable, Sendable {
    public let id: String
    public var title: String
    public var modified: Date
    public var pages: [WhiteboardPage]
    public var currentPage: Int

    public init(id: String, title: String, modified: Date, pages: [WhiteboardPage], currentPage: Int = 0) {
        self.id = id
        self.title = title
        self.modified = modified
        self.pages = pages
        self.currentPage = currentPage
    }

    public var nextPageId: Int { (pages.map(\.id).max() ?? 0) + 1 }
}

/// The whiteboards on this device, a folder for each. A file is replaced as a whole, so an app killed while writing
/// leaves the older one. One thread at a time.
public final class WhiteboardStore: @unchecked Sendable {
    public struct Damaged: Error {}

    private static let board = "board.json"
    private static let picture = "thumb.jpg"
    private static let ink = ".ink"
    private static let damaged = ".damaged"

    private let root: URL
    private let files = FileManager.default

    public init(root: URL) {
        self.root = root
    }

    public func folder(_ id: String) -> URL { root.appendingPathComponent(id, isDirectory: true) }
    public func thumbnail(_ id: String) -> URL { folder(id).appendingPathComponent(Self.picture) }

    /// Newest first. A folder that cannot be read is left alone and not listed.
    public func list() -> [Whiteboard] {
        let names = (try? files.contentsOfDirectory(atPath: root.path)) ?? []
        return names.compactMap { try? load($0) }.sorted { $0.modified > $1.modified }
    }

    public func load(_ id: String) throws -> Whiteboard {
        let data = try Data(contentsOf: folder(id).appendingPathComponent(Self.board))
        var board = try JSONDecoder().decode(Whiteboard.self, from: data)
        // The names come from this app, but a path must never lead out of the folder.
        guard board.id == id, !board.pages.isEmpty,
              board.pages.allSatisfy({ page in page.width > 0 && page.height > 0 && page.source.map(Self.isPlainName) ?? true })
        else { throw Damaged() }
        board.currentPage = min(max(board.currentPage, 0), board.pages.count - 1)
        return board
    }

    public func save(_ board: Whiteboard) throws {
        try Self.write(JSONEncoder().encode(board), to: folder(board.id).appendingPathComponent(Self.board))
    }

    /// The lines of a page; nil if there are none yet.
    public func loadInk(_ id: String, page: Int) throws -> Data? {
        let file = inkFile(id, page)
        return files.fileExists(atPath: file.path) ? try Data(contentsOf: file) : nil
    }

    public func saveInk(_ data: Data, _ id: String, page: Int) throws {
        try Self.write(data, to: inkFile(id, page))
    }

    public func deleteInk(_ id: String, page: Int) throws {
        let file = inkFile(id, page)
        if files.fileExists(atPath: file.path) { try files.removeItem(at: file) }
    }

    /// Sets lines aside that cannot be read, so that drawing on does not overwrite them.
    public func setInkAside(_ id: String, page: Int) throws {
        let file = inkFile(id, page)
        let aside = file.appendingPathExtension(String(Self.damaged.dropFirst()))
        if files.fileExists(atPath: aside.path) { try files.removeItem(at: aside) }
        try files.moveItem(at: file, to: aside)
    }

    /// Removes what no page uses any more: deleted pages, and imports that were cut off. Only while nothing is being
    /// imported into `board`. Damaged files stay.
    public func removeUnused(_ board: Whiteboard) throws {
        var used: Set = [Self.board, Self.picture]
        for page in board.pages {
            used.insert("\(page.id)\(Self.ink)")
            if let source = page.source { used.insert(source) }
        }
        for name in try files.contentsOfDirectory(atPath: folder(board.id).path)
        where !used.contains(name) && !name.hasSuffix(Self.damaged) {
            try files.removeItem(at: folder(board.id).appendingPathComponent(name))
        }
    }

    /// Folders of a first import that never finished. Only before anything is imported.
    public func removeUnfinished() throws {
        guard files.fileExists(atPath: root.path) else { return }
        for name in try files.contentsOfDirectory(atPath: root.path)
        where !files.fileExists(atPath: folder(name).appendingPathComponent(Self.board).path) {
            try files.removeItem(at: folder(name))
        }
    }

    public func delete(_ id: String) throws {
        // Without its list the whiteboard is gone, even if the app is killed before the rest is.
        try files.removeItem(at: folder(id).appendingPathComponent(Self.board))
        try files.removeItem(at: folder(id))
    }

    private func inkFile(_ id: String, _ page: Int) -> URL { folder(id).appendingPathComponent("\(page)\(Self.ink)") }

    private static func isPlainName(_ name: String) -> Bool {
        !name.isEmpty && name != "." && name != ".." && !name.contains("/")
    }

    /// Writes next to `file` first and then takes its place.
    public static func write(_ data: Data, to file: URL) throws {
        try FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        try data.write(to: file, options: .atomic)
    }

    /// A title as a file name that every system takes.
    public static func fileName(_ title: String) -> String {
        let clean = String(title.map { "\\/:*?\"<>|".contains($0) || $0.isNewline ? "-" : $0 }.prefix(80))
            .trimmingCharacters(in: CharacterSet(charactersIn: " ."))
        return (clean.isEmpty ? "CastHop" : clean) + ".pdf"
    }
}
