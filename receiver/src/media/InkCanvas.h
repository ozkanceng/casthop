#pragma once

#include "media/InkStrokes.h"

#include <QColor>
#include <QPointer>
#include <QQuickItem>
#include <QRectF>

#include <array>
#include <vector>

namespace yansit::media {

/**
 * Takes the fingers and the pen on the board and keeps what they draw: one page over the picture, one blank page.
 * InkLayer items draw it. Knows nothing of the video.
 */
class InkCanvas : public QQuickItem {
    Q_OBJECT
    /// Where the picture is shown; lines keep their place in it.
    Q_PROPERTY(QRectF pictureRect READ pictureRect WRITE setPictureRect NOTIFY pictureRectChanged)
    Q_PROPERTY(bool blankPage READ blankPage WRITE setBlankPage NOTIFY blankPageChanged)
    Q_PROPERTY(Tool tool MEMBER m_tool NOTIFY toolChanged)
    Q_PROPERTY(QColor color MEMBER m_color NOTIFY colorChanged)
    /// In units of the picture height.
    Q_PROPERTY(qreal lineWidth MEMBER m_lineWidth NOTIFY lineWidthChanged)
    Q_PROPERTY(bool canUndo READ canUndo NOTIFY inkChanged)
    Q_PROPERTY(bool empty READ isEmpty NOTIFY inkChanged)

public:
    enum Tool { Pen, Highlighter, Eraser };
    Q_ENUM(Tool)

    explicit InkCanvas(QQuickItem* parent = nullptr);

    bool blankPage() const { return m_blankPage; }
    void setBlankPage(bool blank);
    void setPictureRect(const QRectF& rect);
    QRectF pictureRect() const { return m_pictureRect; }
    bool canUndo() const { return page().canUndo(); }
    bool isEmpty() const { return page().empty(); }
    const InkPage& page() const { return m_pages[m_blankPage ? 1 : 0]; }

    Q_INVOKABLE void undo();
    Q_INVOKABLE void clear();
    /// The session is over: nothing of it stays, on both pages.
    Q_INVOKABLE void reset();

signals:
    void pictureRectChanged();
    void blankPageChanged();
    void toolChanged();
    void colorChanged();
    void lineWidthChanged();
    void inkChanged();

protected:
    void mousePressEvent(QMouseEvent* event) override;
    void mouseMoveEvent(QMouseEvent* event) override;
    void mouseReleaseEvent(QMouseEvent* event) override;
    void mouseUngrabEvent() override;
    void touchEvent(QTouchEvent* event) override;
    void touchUngrabEvent() override;

private:
    static constexpr int kMouse = -1;

    InkPage& current() { return m_pages[m_blankPage ? 1 : 0]; }
    InkPoint toPicture(const QPointF& position) const;
    void press(int finger, const QPointF& position);
    void drop(int finger);
    void dropAll();

    std::array<InkPage, 2> m_pages;
    std::vector<int> m_fingers;
    QRectF m_pictureRect;
    bool m_blankPage = false;
    Tool m_tool = Pen;
    QColor m_color = Qt::black;
    qreal m_lineWidth = 0.008;
};

/// Draws the pen or the highlighter lines of a canvas as triangles; with the software scene graph as an image.
class InkLayer : public QQuickItem {
    Q_OBJECT
    Q_PROPERTY(yansit::media::InkCanvas* canvas READ canvas WRITE setCanvas NOTIFY canvasChanged)
    Q_PROPERTY(bool highlighter MEMBER m_highlighter NOTIFY highlighterChanged)
    /// Whether this layer has any line, so an empty one costs nothing.
    Q_PROPERTY(bool used READ used NOTIFY usedChanged)

public:
    explicit InkLayer(QQuickItem* parent = nullptr);

    InkCanvas* canvas() const { return m_canvas; }
    void setCanvas(InkCanvas* canvas);
    bool used() const { return m_used; }

signals:
    void canvasChanged();
    void highlighterChanged();
    void usedChanged();

protected:
    QSGNode* updatePaintNode(QSGNode* old, UpdatePaintNodeData* data) override;

private:
    void refresh();
    QSGNode* paintImage(QSGNode* old, const InkPage::Strokes& strokes);

    QPointer<InkCanvas> m_canvas;
    bool m_highlighter = false;
    bool m_used = false;
};

} // namespace yansit::media
