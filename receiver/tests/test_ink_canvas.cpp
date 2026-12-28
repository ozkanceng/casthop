#include "media/InkCanvas.h"

#include <QGuiApplication>
#include <QImage>
#include <QPointingDevice>
#include <QQuickWindow>
#include <QtTest/QTest>

#include <gtest/gtest.h>

using yansit::media::InkCanvas;
using yansit::media::InkLayer;

namespace {

class InkCanvasTest : public testing::Test {
protected:
    void SetUp() override {
        window.resize(640, 360);
        window.setColor(Qt::white);
        for (QQuickItem* item : {static_cast<QQuickItem*>(&layer), static_cast<QQuickItem*>(&canvas)}) {
            item->setParentItem(window.contentItem());
            item->setSize(QSizeF(640, 360));
        }
        canvas.setPictureRect(QRectF(0, 0, 640, 360));
        canvas.setProperty("color", QColor(Qt::red));
        canvas.setProperty("lineWidth", 0.05); // 18 px
        layer.setCanvas(&canvas);
        window.show();
        ASSERT_TRUE(QTest::qWaitForWindowExposed(&window));
    }

    void drawWithMouse(QPoint from, QPoint to) {
        QTest::mousePress(&window, Qt::LeftButton, {}, from);
        QTest::mouseMove(&window, (from + to) / 2);
        QTest::mouseMove(&window, to);
        QTest::mouseRelease(&window, Qt::LeftButton, {}, to);
    }

    bool redAt(QPoint p) { return window.grabWindow().pixelColor(p) == QColor(Qt::red); }

    QQuickWindow window;
    InkLayer layer;
    InkCanvas canvas;
};

} // namespace

TEST_F(InkCanvasTest, MouseDrawsWhereItMoves) {
    drawWithMouse({100, 100}, {300, 100});
    EXPECT_EQ(canvas.page().finished().size(), 1U);
    EXPECT_TRUE(layer.used());
    EXPECT_TRUE(redAt({200, 100}));
    EXPECT_FALSE(redAt({200, 130}));
}

TEST_F(InkCanvasTest, TapLeavesADot) {
    QTest::mouseClick(&window, Qt::LeftButton, {}, {50, 60});
    EXPECT_TRUE(redAt({50, 60}));
}

TEST_F(InkCanvasTest, TwoFingersDrawTwoLines) {
    // Owned by the test: Qt deletes nothing here and LeakSanitizer sees no leftover.
    const std::unique_ptr<QPointingDevice> screen(QTest::createTouchDevice());
    QTest::touchEvent(&window, screen.get()).press(1, {100, 50}).press(2, {100, 250});
    QTest::touchEvent(&window, screen.get()).move(1, {200, 50}).move(2, {200, 250});
    QTest::touchEvent(&window, screen.get()).move(1, {300, 50}).release(2, {200, 250});
    EXPECT_EQ(canvas.page().finished().size(), 1U);
    QTest::touchEvent(&window, screen.get()).move(1, {400, 50});
    QTest::touchEvent(&window, screen.get()).release(1, {400, 50});
    EXPECT_EQ(canvas.page().finished().size(), 2U);
    EXPECT_TRUE(redAt({350, 50}));
    EXPECT_TRUE(redAt({150, 250}));
    EXPECT_FALSE(redAt({350, 250}));
}

TEST_F(InkCanvasTest, LineStaysOnThePictureWhenItMoves) {
    drawWithMouse({320, 180}, {420, 180});
    canvas.setPictureRect(QRectF(160, 90, 320, 180)); // half the size around the same centre
    EXPECT_TRUE(redAt({365, 180}));
    EXPECT_FALSE(redAt({400, 180}));
}

TEST_F(InkCanvasTest, BlankPageHasItsOwnLines) {
    drawWithMouse({100, 100}, {300, 100});
    canvas.setBlankPage(true);
    EXPECT_TRUE(canvas.isEmpty());
    EXPECT_FALSE(redAt({200, 100}));
    canvas.setBlankPage(false);
    EXPECT_TRUE(redAt({200, 100}));
    canvas.reset();
    EXPECT_FALSE(redAt({200, 100}));
    EXPECT_FALSE(canvas.canUndo());
}

TEST_F(InkCanvasTest, HidingTheCanvasDropsTheLineBeingDrawn) {
    QTest::mousePress(&window, Qt::LeftButton, {}, {100, 100});
    QTest::mouseMove(&window, {200, 100});
    canvas.setVisible(false);
    QTest::mouseRelease(&window, Qt::LeftButton, {}, {200, 100});
    EXPECT_TRUE(canvas.isEmpty());
}

int main(int argc, char* argv[]) {
    testing::InitGoogleTest(&argc, argv);
    const QGuiApplication app(argc, argv);
    return RUN_ALL_TESTS();
}
