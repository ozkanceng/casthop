import CastHopSender
import PencilKit
import SwiftUI

/// The page with its lines. One finger or the Pencil draws, two fingers zoom and move the page.
struct WhiteboardCanvas: UIViewRepresentable {
    let page: WhiteboardPage
    /// Nil while the lines are still being read: nothing can be drawn yet.
    let ink: PageInk?
    let background: UIImage?
    let detail: PageDetail?
    let tool: PKTool
    let penOnly: Bool
    let model: WhiteboardModel
    /// The lines are not observable themselves: a new number has the canvas look at them again.
    let changes: Int

    func makeUIView(context: Context) -> WhiteboardCanvasView { WhiteboardCanvasView(model: model) }

    func updateUIView(_ view: WhiteboardCanvasView, context: Context) {
        view.canvas.tool = tool
        view.canvas.drawingPolicy = penOnly ? .pencilOnly : .anyInput
        view.show(page, ink: ink, background: background, detail: detail)
    }
}

final class WhiteboardCanvasView: UIView, PKCanvasViewDelegate, UIPencilInteractionDelegate {
    private static let maxZoom = 6.0
    private static let zoomed = 1.05

    let canvas = PageCanvas()
    private let model: WhiteboardModel
    private let paper = UIImageView()
    private let detailView = UIImageView()
    /// Hides what runs over the edge of the page.
    private let surround = CAShapeLayer()

    private var page: WhiteboardPage?
    private var ink: PageInk?
    private var detail: PageDetail?
    private var fittedSize = CGSize.zero
    private var settling: DispatchWorkItem?

    init(model: WhiteboardModel) {
        self.model = model
        super.init(frame: .zero)
        clipsToBounds = true
        backgroundColor = UIColor(Tokens.surfaceContainer)
        // PencilKit swaps black and white in the dark mode; paper is always white.
        canvas.overrideUserInterfaceStyle = .light
        canvas.backgroundColor = .clear
        canvas.isOpaque = false
        canvas.delegate = self
        canvas.contentInsetAdjustmentBehavior = .never
        canvas.showsVerticalScrollIndicator = false
        canvas.showsHorizontalScrollIndicator = false
        canvas.bouncesZoom = false
        canvas.alwaysBounceVertical = false
        canvas.alwaysBounceHorizontal = false
        canvas.scrollsToTop = false
        paper.backgroundColor = .white
        paper.contentMode = .scaleToFill
        detailView.contentMode = .scaleToFill
        // Below the canvas and not in it: PencilKit orders its own subviews. They follow it in place().
        paper.addSubview(detailView)
        addSubview(paper)
        addSubview(canvas)
        surround.fillRule = .evenOdd
        layer.addSublayer(surround)
        colorSurround()
        registerForTraitChanges([UITraitUserInterfaceStyle.self]) { (view: Self, _) in view.colorSurround() }
        let touches = PencilTouches(target: nil, action: nil)
        touches.onTouch = { [weak model] in model?.pencilUsed() }
        addGestureRecognizer(touches)
        let pencil = UIPencilInteraction()
        pencil.delegate = self
        addInteraction(pencil)
        isAccessibilityElement = true
        accessibilityTraits = .allowsDirectInteraction
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { nil }

    func show(_ page: WhiteboardPage, ink: PageInk?, background: UIImage?, detail: PageDetail?) {
        let newPage = self.page?.id != page.id
        // PencilKit reports a line a moment after it was finished; the page may have been turned meanwhile.
        if let old = self.ink, old !== ink, old.drawing != canvas.drawing {
            old.change(canvas.drawing)
            Task { model.inkChanged(old) }
        }
        self.page = page
        self.ink = ink
        self.detail = detail?.page == page.id ? detail : nil
        paper.image = background
        detailView.image = self.detail?.image
        canvas.isUserInteractionEnabled = ink != nil
        canvas.page = page.rect
        if newPage { fit() }
        let drawing = ink?.drawing ?? PKDrawing()
        if canvas.drawing != drawing { canvas.drawing = drawing }
        place()
    }

    // MARK: Place of the page

    override func layoutSubviews() {
        super.layoutSubviews()
        canvas.frame = bounds
        surround.frame = bounds
        if bounds.size != fittedSize { fit() }
    }

    /// Layers do not follow the light and dark mode themselves.
    private func colorSurround() {
        surround.fillColor = UIColor(Tokens.surfaceContainer).resolvedColor(with: traitCollection).cgColor
    }

    private var fitScale: Double {
        guard let page, bounds.width > 0, bounds.height > 0 else { return 1 }
        return min(bounds.width / page.width, bounds.height / page.height)
    }

    private func fit() {
        guard let page, bounds.width > 0, bounds.height > 0 else { return }
        fittedSize = bounds.size
        let scale = fitScale
        canvas.minimumZoomScale = scale
        canvas.maximumZoomScale = scale * Self.maxZoom
        canvas.zoomScale = scale
        canvas.contentSize = CGSize(width: page.width * scale, height: page.height * scale)
        place()
        canvas.contentOffset = CGPoint(x: -canvas.contentInset.left, y: -canvas.contentInset.top)
        model.viewSize(bounds.size, pixels: Double(traitCollection.displayScale))
        settle()
    }

    /// Centres a page that is smaller than the screen and keeps the pictures behind the lines.
    private func place() {
        guard let page else { return }
        let scale = canvas.zoomScale
        let size = CGSize(width: page.width * scale, height: page.height * scale)
        let x = max(0, (bounds.width - size.width) / 2), y = max(0, (bounds.height - size.height) / 2)
        let insets = UIEdgeInsets(top: y, left: x, bottom: y, right: x)
        if canvas.contentInset != insets { canvas.contentInset = insets }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        let shown = CGRect(origin: CGPoint(x: -canvas.contentOffset.x, y: -canvas.contentOffset.y), size: size)
        paper.frame = shown
        if let part = detail?.part {
            detailView.frame = CGRect(x: part.minX * scale, y: part.minY * scale, width: part.width * scale, height: part.height * scale)
        }
        let path = CGMutablePath()
        path.addRect(bounds)
        path.addRect(shown.intersection(bounds))
        surround.path = path
        CATransaction.commit()
    }

    func scrollViewDidScroll(_ scrollView: UIScrollView) {
        place()
        settle()
    }

    func scrollViewDidZoom(_ scrollView: UIScrollView) {
        place()
        settle()
    }

    /// Once the page has come to rest, a zoomed PDF is drawn again in the pixels of the screen.
    private func settle() {
        settling?.cancel()
        let work = DispatchWorkItem { [weak self] in
            guard let self, let page else { return }
            let scale = canvas.zoomScale
            let visible = CGRect(x: canvas.contentOffset.x / scale, y: canvas.contentOffset.y / scale,
                                 width: bounds.width / scale, height: bounds.height / scale).intersection(page.rect)
            model.settled(page: page.id, part: visible, scale: scale, zoomed: scale > fitScale * Self.zoomed)
        }
        settling = work
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.15, execute: work)
    }

    // MARK: Lines

    func canvasViewDidBeginUsingTool(_ canvasView: PKCanvasView) {
        ink?.beginStep()
    }

    func canvasViewDrawingDidChange(_ canvasView: PKCanvasView) {
        // Also called for a drawing that was set here.
        guard let ink, ink.drawing != canvasView.drawing else { return }
        ink.change(canvasView.drawing)
        model.inkChanged(ink)
    }

    // MARK: Pencil

    func pencilInteractionDidTap(_ interaction: UIPencilInteraction) {
        guard UIPencilInteraction.preferredTapAction != .ignore else { return }
        model.toggleEraser()
    }
}

/// Without the undo of the window: three-finger gestures would undo behind the buttons' back.
final class PageCanvas: PKCanvasView {
    var page = CGRect.zero

    override var undoManager: UndoManager? { nil }
    override var editingInteractionConfiguration: UIEditingInteractionConfiguration { .none }

    /// Beside the page there is nothing to draw on.
    override func point(inside point: CGPoint, with event: UIEvent?) -> Bool {
        let scale = zoomScale
        return super.point(inside: point, with: event)
            && page.contains(CGPoint(x: point.x / scale, y: point.y / scale))
    }
}

/// Only watches for the Pencil.
private final class PencilTouches: UIGestureRecognizer {
    var onTouch: () -> Void = {}

    override init(target: Any?, action: Selector?) {
        super.init(target: target, action: action)
        allowedTouchTypes = [UITouch.TouchType.pencil.rawValue as NSNumber]
        cancelsTouchesInView = false
        delaysTouchesEnded = false
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        onTouch()
        state = .failed
    }
}
