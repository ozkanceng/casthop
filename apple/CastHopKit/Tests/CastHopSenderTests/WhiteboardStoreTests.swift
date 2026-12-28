import XCTest
@testable import CastHopSender

final class WhiteboardStoreTests: XCTestCase {
    private var root: URL!
    private var store: WhiteboardStore!

    override func setUpWithError() throws {
        root = FileManager.default.temporaryDirectory.appendingPathComponent("whiteboards-\(UUID().uuidString)")
        store = WhiteboardStore(root: root)
    }

    override func tearDownWithError() throws {
        if FileManager.default.fileExists(atPath: root.path) { try FileManager.default.removeItem(at: root) }
    }

    private func board(_ id: String, modified: TimeInterval = 0, pages: [WhiteboardPage] = [WhiteboardPage(id: 1)]) -> Whiteboard {
        Whiteboard(id: id, title: "Ders \(id)", modified: Date(timeIntervalSince1970: modified), pages: pages)
    }

    private func names(_ id: String) throws -> Set<String> {
        Set(try FileManager.default.contentsOfDirectory(atPath: store.folder(id).path))
    }

    func testListIsEmptyWithoutAFolder() throws {
        XCTAssertEqual(store.list(), [])
        try store.removeUnfinished()
    }

    func testABoardComesBackAsItWas() throws {
        var saved = board("a", modified: 5, pages: [
            WhiteboardPage(id: 1),
            .shaped(id: 2, width: 595, height: 842, source: "source-x.pdf", sourcePage: 3),
        ])
        saved.currentPage = 1
        try store.save(saved)
        let loaded = try WhiteboardStore(root: root).load("a")
        XCTAssertEqual(loaded, saved)
        XCTAssertEqual(loaded.nextPageId, 3)
        XCTAssertTrue(loaded.pages[1].isPdf)
        XCTAssertEqual(loaded.pages[1].height, 1600)
    }

    func testListIsNewestFirstAndSkipsWhatCannotBeRead() throws {
        try store.save(board("old", modified: 1))
        try store.save(board("new", modified: 2))
        try WhiteboardStore.write(Data("{".utf8), to: store.folder("bad").appendingPathComponent("board.json"))
        XCTAssertEqual(store.list().map(\.id), ["new", "old"])
        XCTAssertTrue(FileManager.default.fileExists(atPath: store.folder("bad").path))
    }

    func testASourceOutsideTheFolderIsRefused() throws {
        try store.save(board("a", pages: [WhiteboardPage(id: 1, source: "../b/source.pdf")]))
        XCTAssertThrowsError(try store.load("a"))
    }

    func testAPageThatIsGoneIsNotShown() throws {
        var saved = board("a")
        saved.currentPage = 7
        try store.save(saved)
        XCTAssertEqual(try store.load("a").currentPage, 0)
    }

    func testInkIsKeptPerPage() throws {
        XCTAssertNil(try store.loadInk("a", page: 1))
        try store.saveInk(Data([1, 2]), "a", page: 1)
        try store.saveInk(Data([3]), "a", page: 2)
        XCTAssertEqual(try store.loadInk("a", page: 1), Data([1, 2]))
        try store.deleteInk("a", page: 1)
        try store.deleteInk("a", page: 1)
        XCTAssertNil(try store.loadInk("a", page: 1))
        XCTAssertEqual(try store.loadInk("a", page: 2), Data([3]))
    }

    func testDamagedInkIsSetAsideAndStays() throws {
        try store.save(board("a"))
        try store.saveInk(Data([1]), "a", page: 1)
        try store.setInkAside("a", page: 1)
        XCTAssertNil(try store.loadInk("a", page: 1))
        try store.removeUnused(board("a"))
        XCTAssertEqual(try names("a"), ["board.json", "1.ink.damaged"])
    }

    func testOnlyUnusedFilesAreRemoved() throws {
        let saved = board("a", pages: [WhiteboardPage(id: 1), WhiteboardPage(id: 2, source: "source-x.jpg")])
        try store.save(saved)
        for page in 1...3 { try store.saveInk(Data([1]), "a", page: page) }
        for name in ["source-x.jpg", "source-y.pdf", "thumb.jpg"] {
            try WhiteboardStore.write(Data([1]), to: store.folder("a").appendingPathComponent(name))
        }
        try store.removeUnused(saved)
        XCTAssertEqual(try names("a"), ["board.json", "thumb.jpg", "1.ink", "2.ink", "source-x.jpg"])
    }

    func testDeleteAndUnfinishedImports() throws {
        try store.save(board("a"))
        try store.save(board("b"))
        try WhiteboardStore.write(Data([1]), to: store.folder("c").appendingPathComponent("source-x.pdf"))
        try store.delete("a")
        try store.removeUnfinished()
        XCTAssertEqual(try FileManager.default.contentsOfDirectory(atPath: root.path), ["b"])
    }

    func testFileNames() {
        XCTAssertEqual(WhiteboardStore.fileName("Tahta 3/4: 10:15"), "Tahta 3-4- 10-15.pdf")
        XCTAssertEqual(WhiteboardStore.fileName(" .. "), "CastHop.pdf")
        XCTAssertEqual(WhiteboardStore.fileName(String(repeating: "a", count: 200)).count, 84)
    }

    func testExtremeShapesStayVisible() {
        let page = WhiteboardPage.shaped(id: 1, width: 10_000, height: 10, source: "a.jpg")
        XCTAssertEqual(page.width, 1600)
        XCTAssertEqual(page.height, 80)
    }
}
