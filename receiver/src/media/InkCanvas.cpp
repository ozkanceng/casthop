#include "media/InkCanvas.h"

#include <QImage>
#include <QMouseEvent>
#include <QPainter>
#include <QPainterPath>
#include <QQuickWindow>
#include <QSGGeometryNode>
#include <QSGRendererInterface>
#include <QSGSimpleTextureNode>
#include <QSGTexture>
#include <QSGVertexColorMaterial>
#include <QTouchEvent>

#include <algorithm>
#include <cmath>
#include <unordered_map>
#include <utility>

namespace yansit::media {

InkCanvas::InkCanvas(QQuickItem* parent) : QQuickItem(parent) {
    setAcceptedMouseButtons(Qt::LeftButton);
    setAcceptTouchEvents(true);
}

void InkCanvas::setBlankPage(bool blank) {
    if (blank == m_blankPage)
        return;
    dropAll();
    m_blankPage = blank;
    emit blankPageChanged();
    emit inkChanged();
}

void InkCanvas::setPictureRect(const QRectF& rect) {
    if (rect == m_pictureRect)
        return;
    m_pictureRect = rect;
    emit pictureRectChanged();
}

void InkCanvas::undo() {
    current().undo();
    emit inkChanged();
}

void InkCanvas::clear() {
    current().clear();
    emit inkChanged();
}

void InkCanvas::reset() {
    m_fingers.clear();
    for (InkPage& page : m_pages)
        page.reset();
    emit inkChanged();
}

InkPoint InkCanvas::toPicture(const QPointF& position) const {
    const QPointF p = (position - m_pictureRect.center()) / m_pictureRect.height();
    return {float(p.x()), float(p.y())};
}

void InkCanvas::press(int finger, const QPointF& position) {
    if (m_pictureRect.isEmpty())
        return;
    drop(finger);
    m_fingers.push_back(finger);
    if (m_tool == Eraser)
        current().beginErase(finger, toPicture(position), float(m_lineWidth));
    else
        current().begin(finger, toPicture(position), float(m_lineWidth), m_color.rgba(), m_tool == Highlighter);
}

void InkCanvas::drop(int finger) {
    if (std::erase(m_fingers, finger) > 0)
        current().cancel(finger);
}

void InkCanvas::dropAll() {
    for (const int finger : std::exchange(m_fingers, {}))
        current().cancel(finger);
}

void InkCanvas::mousePressEvent(QMouseEvent* event) {
    press(kMouse, event->position());
    emit inkChanged();
}

void InkCanvas::mouseMoveEvent(QMouseEvent* event) {
    current().move(kMouse, toPicture(event->position()));
    emit inkChanged();
}

void InkCanvas::mouseReleaseEvent(QMouseEvent* event) {
    current().move(kMouse, toPicture(event->position()));
    current().end(kMouse);
    std::erase(m_fingers, kMouse);
    emit inkChanged();
}

void InkCanvas::mouseUngrabEvent() {
    drop(kMouse); // nothing to drop after a release
    emit inkChanged();
}

void InkCanvas::touchEvent(QTouchEvent* event) {
    if (event->type() == QEvent::TouchCancel) {
        touchUngrabEvent();
        return;
    }
    for (const QEventPoint& point : event->points()) {
        switch (point.state()) {
        case QEventPoint::Pressed:
            press(point.id(), point.position());
            break;
        case QEventPoint::Updated:
            current().move(point.id(), toPicture(point.position()));
            break;
        case QEventPoint::Released:
            current().move(point.id(), toPicture(point.position()));
            current().end(point.id());
            std::erase(m_fingers, point.id());
            break;
        default:
            break;
        }
    }
    event->accept();
    emit inkChanged();
}

void InkCanvas::touchUngrabEvent() {
    dropAll();
    emit inkChanged();
}

namespace {

/// The triangles of one line, in pieces of kInkMeshPoints.
class StrokeNode : public QSGNode {
public:
    StrokeNode() { setFlag(OwnedByParent, false); } // InkNode keeps it while lines are reordered

    void update(const InkStroke& stroke, QPointF origin, float scale, float feather) {
        const bool finishing = m_live && !stroke.live;
        if (m_points == stroke.points.size() && !stroke.live && !finishing)
            return;
        // The pieces before the last one are complete and never change.
        std::size_t first = m_points == 0 ? 0 : (m_points - 1) / kInkMeshPoints;
        const std::size_t count = stroke.points.size();
        for (; first * kInkMeshPoints < count; ++first) {
            const std::size_t from = first * kInkMeshPoints;
            const std::size_t to = std::min(count, from + kInkMeshPoints + 1); // one shared point
            std::vector<InkPoint> pixels;
            pixels.reserve(kInkMeshPoints + 2);
            const auto add = [&](InkPoint p) {
                pixels.push_back({float(origin.x()) + p.x * scale, float(origin.y()) + p.y * scale});
            };
            std::for_each(stroke.points.begin() + std::ptrdiff_t(from), stroke.points.begin() + std::ptrdiff_t(to), add);
            if (stroke.live && from + kInkMeshPoints >= count) // the last piece
                add(stroke.tail);
            setPiece(int(first), inkMesh(pixels.data(), pixels.size(), stroke.width * scale, feather), stroke.color);
        }
        m_points = count;
        m_live = stroke.live;
    }

private:
    void setPiece(int index, const InkMesh& mesh, QRgb color) {
        auto* node = index < childCount() ? static_cast<QSGGeometryNode*>(childAtIndex(index)) : nullptr;
        if (!node) {
            node = new QSGGeometryNode;
            auto* geometry = new QSGGeometry(QSGGeometry::defaultAttributes_ColoredPoint2D(), 0, 0);
            geometry->setDrawingMode(QSGGeometry::DrawTriangles);
            node->setGeometry(geometry);
            node->setMaterial(new QSGVertexColorMaterial);
            node->setFlags(OwnsGeometry | OwnsMaterial);
            appendChildNode(node);
        }
        QSGGeometry* geometry = node->geometry();
        geometry->allocate(int(mesh.vertices.size()), int(mesh.indices.size()));
        QSGGeometry::ColoredPoint2D* out = geometry->vertexDataAsColoredPoint2D();
        for (const InkVertex& v : mesh.vertices) // premultiplied
            (out++)->set(v.x, v.y, uchar(std::lround(float(qRed(color)) * v.alpha)),
                         uchar(std::lround(float(qGreen(color)) * v.alpha)),
                         uchar(std::lround(float(qBlue(color)) * v.alpha)), uchar(std::lround(255 * v.alpha)));
        std::copy(mesh.indices.begin(), mesh.indices.end(), geometry->indexDataAsUShort());
        node->markDirty(DirtyGeometry);
    }

    std::size_t m_points = 0;
    bool m_live = false;
};

/// All lines of a layer. A line keeps its node (and its triangles) as long as it is shown.
class InkNode : public QSGNode {
public:
    ~InkNode() override { removeAllChildNodes(); }

    void update(const InkPage::Strokes& strokes, QPointF origin, float scale, float feather) {
        if (origin != m_origin || scale != m_scale || feather != m_feather) {
            removeAllChildNodes();
            m_shown.clear();
            m_nodes.clear();
            m_origin = origin;
            m_scale = scale;
            m_feather = feather;
        }
        // Drawing only adds at the end: keep what is in place and touch the rest.
        const auto [keptEnd, unused] = std::mismatch(m_shown.begin(), m_shown.end(), strokes.begin(), strokes.end());
        const auto kept = std::size_t(keptEnd - m_shown.begin());
        for (std::size_t i = kept; i < m_shown.size(); ++i)
            removeChildNode(m_nodes.at(m_shown[i]).get());
        std::unordered_map<std::shared_ptr<const InkStroke>, std::unique_ptr<StrokeNode>> nodes;
        for (std::size_t i = 0; i < strokes.size(); ++i) {
            const auto known = m_nodes.find(strokes[i]);
            auto node = known != m_nodes.end() ? std::move(known->second) : std::make_unique<StrokeNode>();
            node->update(*strokes[i], origin, scale, feather);
            if (i >= kept)
                appendChildNode(node.get());
            nodes.emplace(strokes[i], std::move(node));
        }
        m_nodes = std::move(nodes);
        m_shown = strokes;
    }

private:
    InkPage::Strokes m_shown;
    std::unordered_map<std::shared_ptr<const InkStroke>, std::unique_ptr<StrokeNode>> m_nodes;
    QPointF m_origin;
    float m_scale = 0;
    float m_feather = 0;
};

class ImageNode : public QSGSimpleTextureNode {
public:
    ~ImageNode() override { delete texture(); }
};

} // namespace

InkLayer::InkLayer(QQuickItem* parent) : QQuickItem(parent) { setFlag(ItemHasContents); }

void InkLayer::setCanvas(InkCanvas* canvas) {
    if (canvas == m_canvas)
        return;
    if (m_canvas)
        disconnect(m_canvas, nullptr, this, nullptr);
    m_canvas = canvas;
    if (canvas) {
        connect(canvas, &InkCanvas::inkChanged, this, &InkLayer::refresh);
        connect(canvas, &InkCanvas::pictureRectChanged, this, &InkLayer::refresh);
    }
    emit canvasChanged();
    refresh();
}

void InkLayer::refresh() {
    bool used = false;
    if (m_canvas) {
        const InkPage::Strokes strokes = m_canvas->page().visible();
        used = std::any_of(strokes.begin(), strokes.end(), [this](const auto& s) { return s->highlighter == m_highlighter; });
    }
    if (used != m_used) {
        m_used = used;
        emit usedChanged();
    }
    update();
}

QSGNode* InkLayer::updatePaintNode(QSGNode* old, UpdatePaintNodeData*) {
    InkPage::Strokes strokes;
    if (m_canvas && !m_canvas->pictureRect().isEmpty()) {
        strokes = m_canvas->page().visible();
        std::erase_if(strokes, [this](const auto& s) { return s->highlighter != m_highlighter; });
    }
    if (strokes.empty()) {
        delete old;
        return nullptr;
    }
    if (window()->rendererInterface()->graphicsApi() == QSGRendererInterface::Software)
        return paintImage(old, strokes); // it cannot draw triangles
    auto* node = old ? static_cast<InkNode*>(old) : new InkNode;
    node->update(strokes, m_canvas->pictureRect().center(), float(m_canvas->pictureRect().height()),
                 float(1 / window()->effectiveDevicePixelRatio()));
    return node;
}

QSGNode* InkLayer::paintImage(QSGNode* old, const InkPage::Strokes& strokes) {
    const qreal dpr = window()->effectiveDevicePixelRatio();
    const QSize pixels = (size() * dpr).toSize();
    if (pixels.isEmpty()) {
        delete old;
        return nullptr;
    }
    QImage image(pixels, QImage::Format_ARGB32_Premultiplied);
    image.setDevicePixelRatio(dpr);
    image.fill(Qt::transparent);
    QPainter painter(&image);
    painter.setRenderHint(QPainter::Antialiasing);
    painter.translate(m_canvas->pictureRect().center());
    painter.scale(m_canvas->pictureRect().height(), m_canvas->pictureRect().height());
    for (const auto& stroke : strokes) {
        QPainterPath path(QPointF(stroke->points.front().x, stroke->points.front().y));
        for (const InkPoint p : stroke->points)
            path.lineTo(p.x, p.y);
        if (stroke->live)
            path.lineTo(stroke->tail.x, stroke->tail.y);
        painter.setPen(QPen(QColor::fromRgb(stroke->color), stroke->width, Qt::SolidLine, Qt::RoundCap, Qt::RoundJoin));
        if (path.elementCount() == 1) // a dot
            painter.drawPoint(path.currentPosition());
        else
            painter.drawPath(path);
    }
    painter.end();

    auto* node = old ? static_cast<ImageNode*>(old) : new ImageNode;
    QSGTexture* previous = node->texture();
    node->setTexture(window()->createTextureFromImage(image, QQuickWindow::TextureHasAlphaChannel));
    delete previous;
    node->setRect(boundingRect());
    return node;
}

} // namespace yansit::media
