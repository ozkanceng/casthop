import CastHopSender
import ImageIO
import PDFKit
import PencilKit
import UIKit
import UniformTypeIdentifiers

enum WhiteboardError: Error { case locked, unreadable }

/// The PDF and photo pages of one whiteboard. One thread at a time.
final class WhiteboardPictures: @unchecked Sendable {
    /// A photo of a sheet stays readable; three of them fit into memory.
    private static let photoLongSide = 2560
    private static let photoQuality = 0.9
    /// The longer side of a shared page in points: A4 and wide pages alike.
    private static let sharedLongSide = 842.0

    private let folder: URL
    private var documents: [String: PDFDocument] = [:]

    init(folder: URL) {
        self.folder = folder
    }

    /// A part of the background, `scale` pixels per page unit. Nil for an empty page.
    func background(_ page: WhiteboardPage, part: CGRect? = nil, scale: Double) throws -> UIImage? {
        guard let source = page.source else { return nil }
        guard page.isPdf else {
            guard let image = UIImage(contentsOfFile: folder.appendingPathComponent(source).path) else {
                throw WhiteboardError.unreadable
            }
            return image.preparingForDisplay() ?? image
        }
        let pdf = try pdfPage(page, source: source)
        let whole = page.rect
        let part = part ?? whole
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let size = CGSize(width: max(1, (part.width * scale).rounded()), height: max(1, (part.height * scale).rounded()))
        return UIGraphicsImageRenderer(size: size, format: format).image { context in
            context.cgContext.scaleBy(x: scale, y: scale)
            context.cgContext.translateBy(x: -part.minX, y: -part.minY)
            Self.draw(pdf, in: context.cgContext, to: whole)
        }
    }

    private func pdfPage(_ page: WhiteboardPage, source: String) throws -> PDFPage {
        let document = try documents[source] ?? Self.open(folder.appendingPathComponent(source))
        documents[source] = document
        guard let pdf = document.page(at: page.sourcePage) else { throw WhiteboardError.unreadable }
        return pdf
    }

    /// PDFKit keeps what it has drawn; a long PDF must not fill the memory.
    func forget() {
        documents = [:]
    }

    private static func open(_ file: URL) throws -> PDFDocument {
        guard let document = PDFDocument(url: file) else { throw WhiteboardError.unreadable }
        guard !document.isLocked else { throw WhiteboardError.locked }
        guard document.pageCount > 0 else { throw WhiteboardError.unreadable }
        return document
    }

    /// The size as shown: PDF pages carry a rotation of their own.
    private static func size(_ page: PDFPage) -> CGSize {
        let box = page.bounds(for: .cropBox)
        return page.rotation % 180 == 0 ? box.size : CGSize(width: box.height, height: box.width)
    }

    /// Into a context whose y axis points down.
    static func draw(_ page: PDFPage, in context: CGContext, to rect: CGRect) {
        let size = size(page)
        guard size.width > 0, size.height > 0 else { return }
        context.saveGState()
        context.setFillColor(UIColor.white.cgColor)
        context.fill(rect)
        context.clip(to: rect)
        context.translateBy(x: rect.minX, y: rect.maxY)
        context.scaleBy(x: rect.width / size.width, y: -rect.height / size.height)
        // Turns the page and moves its box to the origin.
        page.draw(with: .cropBox, to: context)
        context.restoreGState()
    }

    // MARK: Import

    /// Copies a PDF into the folder and lists its pages. The original may be gone tomorrow.
    func importPdf(_ url: URL, firstId: Int) throws -> [WhiteboardPage] {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        let name = "source-\(UUID().uuidString).pdf"
        let file = folder.appendingPathComponent(name)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try FileManager.default.copyItem(at: url, to: file)
        do {
            let document = try Self.open(file)
            return try (0..<document.pageCount).map { index in
                guard let page = document.page(at: index) else { throw WhiteboardError.unreadable }
                let size = Self.size(page)
                return .shaped(id: firstId + index, width: size.width, height: size.height, source: name, sourcePage: index)
            }
        } catch {
            try FileManager.default.removeItem(at: file)
            throw error
        }
    }

    /// Saves a picture upright and not larger than needed, on white where it is transparent.
    func importPhoto(_ data: Data, id: Int) throws -> WhiteboardPage {
        let options = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: Self.photoLongSide,
        ] as CFDictionary
        guard let source = CGImageSourceCreateWithData(data as CFData, nil),
              let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options) else { throw WhiteboardError.unreadable }
        let size = CGSize(width: image.width, height: image.height)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let jpeg = UIGraphicsImageRenderer(size: size, format: format).jpegData(withCompressionQuality: Self.photoQuality) {
            UIColor.white.setFill()
            $0.fill(CGRect(origin: .zero, size: size))
            UIImage(cgImage: image).draw(in: CGRect(origin: .zero, size: size))
        }
        let name = "source-\(UUID().uuidString).jpg"
        try WhiteboardStore.write(jpeg, to: folder.appendingPathComponent(name))
        return .shaped(id: id, width: size.width, height: size.height, source: name)
    }

    // MARK: Export

    /// Writes the pages one after the other. `ink` is asked for each page; `progress` returns false to stop.
    func writePdf(_ pages: [WhiteboardPage], to file: URL, ink: (WhiteboardPage) throws -> PKDrawing,
                  progress: (Int) -> Bool) throws {
        var failure: Error?
        try UIGraphicsPDFRenderer(bounds: .zero).writePDF(to: file) { context in
            for (index, page) in pages.enumerated() {
                let goOn = autoreleasepool { () -> Bool in
                    do {
                        let drawing = try ink(page)
                        let scale = Self.sharedLongSide / max(page.width, page.height)
                        let size = CGSize(width: page.width * scale, height: page.height * scale)
                        context.beginPage(withBounds: CGRect(origin: .zero, size: size), pageInfo: [:])
                        context.cgContext.scaleBy(x: scale, y: scale)
                        if let source = page.source {
                            if page.isPdf {
                                Self.draw(try pdfPage(page, source: source), in: context.cgContext, to: page.rect)
                            } else {
                                try background(page, scale: 1)?.draw(in: page.rect)
                            }
                        }
                        Self.draw(drawing, on: page, scale: 2)
                        return progress(index + 1)
                    } catch {
                        failure = error
                        return false
                    }
                }
                if index % 8 == 7 { forget() }
                if !goOn { return }
            }
        }
        if let failure { throw failure }
    }

    /// A small picture for the list.
    static func thumbnail(_ page: WhiteboardPage, background: UIImage?, drawing: PKDrawing) -> Data {
        let scale = 480 / WhiteboardPage.longSide
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let size = CGSize(width: max(1, page.width * scale), height: max(1, page.height * scale))
        return UIGraphicsImageRenderer(size: size, format: format).jpegData(withCompressionQuality: 0.85) { context in
            UIColor.white.setFill()
            context.fill(CGRect(origin: .zero, size: size))
            context.cgContext.scaleBy(x: scale, y: scale)
            background?.draw(in: page.rect)
            draw(drawing, on: page, scale: 1)
        }
    }

    /// Markers first, and mixed with the page, so that they never cover what is written.
    private static func draw(_ drawing: PKDrawing, on page: WhiteboardPage, scale: Double) {
        let markers = drawing.strokes.filter { $0.ink.inkType == .marker }
        let pens = drawing.strokes.filter { $0.ink.inkType != .marker }
        // PencilKit swaps black and white in the dark mode; paper is always white.
        UITraitCollection(userInterfaceStyle: .light).performAsCurrent {
            for (strokes, mode) in [(markers, CGBlendMode.multiply), (pens, .normal)] where !strokes.isEmpty {
                let part = PKDrawing(strokes: strokes)
                let area = part.bounds.insetBy(dx: -2, dy: -2).intersection(page.rect)
                guard !area.isEmpty else { continue }
                part.image(from: area, scale: scale).draw(in: area, blendMode: mode, alpha: 1)
            }
        }
    }
}

extension WhiteboardPage {
    var rect: CGRect { CGRect(x: 0, y: 0, width: width, height: height) }
}
