#include "media/InkStrokes.h"

#include <gtest/gtest.h>

#include <algorithm>
#include <cmath>

using namespace yansit::media;

namespace {

constexpr std::uint32_t kRed = 0xFFE02424;

void draw(InkPage& page, std::initializer_list<InkPoint> points, int finger = 0) {
    page.begin(finger, *points.begin(), 0.01F, kRed, false);
    for (const InkPoint p : points)
        page.move(finger, p);
    page.end(finger);
}

/// Area covered with full alpha, counting overlaps twice.
float solidArea(const InkMesh& mesh) {
    float sum = 0;
    for (std::size_t i = 0; i + 2 < mesh.indices.size(); i += 3) {
        const InkVertex& a = mesh.vertices[mesh.indices[i]];
        const InkVertex& b = mesh.vertices[mesh.indices[i + 1]];
        const InkVertex& c = mesh.vertices[mesh.indices[i + 2]];
        if (a.alpha + b.alpha + c.alpha == 3)
            sum += std::abs((b.x - a.x) * (c.y - a.y) - (c.x - a.x) * (b.y - a.y)) / 2;
    }
    return sum;
}

} // namespace

TEST(Ink, LineEndsWhereTheFingerDoes) {
    InkPage page;
    draw(page, {{0, 0}, {0.1F, 0}, {0.1F, 0.1F}});
    ASSERT_EQ(page.finished().size(), 1U);
    const InkStroke& stroke = *page.finished().front();
    EXPECT_FALSE(stroke.live);
    EXPECT_FLOAT_EQ(stroke.points.front().x, 0);
    EXPECT_NEAR(stroke.points.back().x, 0.1F, 1e-5);
    EXPECT_NEAR(stroke.points.back().y, 0.1F, 1e-5);
    // Dense enough for the eraser, and the corner is rounded.
    for (std::size_t i = 1; i < stroke.points.size(); ++i)
        EXPECT_LE(std::hypot(stroke.points[i].x - stroke.points[i - 1].x, stroke.points[i].y - stroke.points[i - 1].y), 0.0085F);
    EXPECT_TRUE(std::none_of(stroke.points.begin(), stroke.points.end(), [](InkPoint p) { return p.x > 0.0999F && p.y < 0.001F; }));
}

TEST(Ink, TremblingFingerLeavesADot) {
    InkPage page;
    draw(page, {{0.2F, 0.2F}, {0.2005F, 0.2F}, {0.2F, 0.2005F}});
    ASSERT_EQ(page.finished().size(), 1U);
    EXPECT_EQ(page.finished().front()->points.size(), 1U);
}

TEST(Ink, FingersDrawIndependently) {
    InkPage page;
    page.begin(1, {0, 0}, 0.01F, kRed, false);
    page.begin(2, {0.5F, 0}, 0.01F, kRed, true);
    page.move(1, {0, 0.1F});
    page.move(2, {0.5F, 0.2F});
    EXPECT_EQ(page.visible().size(), 2U);
    page.end(2);
    page.move(1, {0, 0.3F});
    page.end(1);
    ASSERT_EQ(page.finished().size(), 2U);
    EXPECT_TRUE(page.finished()[0]->highlighter);
    EXPECT_NEAR(page.finished()[1]->points.back().y, 0.3F, 1e-5);
}

TEST(Ink, CancelledLineIsGone) {
    InkPage page;
    page.begin(1, {0, 0}, 0.01F, kRed, false);
    page.move(1, {0, 0.1F});
    page.cancel(1);
    EXPECT_TRUE(page.empty());
    EXPECT_FALSE(page.canUndo());
}

TEST(Ink, EraserCutsALineInTwoAsOneUndoStep) {
    InkPage page;
    draw(page, {{-0.4F, 0}, {0.4F, 0}});
    page.beginErase(0, {0, -0.2F}, 0.1F);
    page.move(0, {0, -0.01F});
    page.move(0, {0, 0.2F});
    page.end(0);
    ASSERT_EQ(page.finished().size(), 2U);
    EXPECT_NEAR(page.finished()[0]->points.back().x, -0.055F, 0.009F);
    EXPECT_NEAR(page.finished()[1]->points.front().x, 0.055F, 0.009F);
    EXPECT_EQ(page.finished()[1]->color, kRed);
    page.undo();
    EXPECT_EQ(page.finished().size(), 1U);
    page.undo();
    EXPECT_TRUE(page.empty());
    EXPECT_FALSE(page.canUndo());
}

TEST(Ink, EraserHitsBetweenTwoFastPoints) {
    InkPage page;
    draw(page, {{0, 0}});
    page.beginErase(0, {-0.5F, 0}, 0.02F);
    page.move(0, {0.5F, 0});
    page.end(0);
    EXPECT_TRUE(page.empty());
}

TEST(Ink, EraserOverNothingIsNoUndoStep) {
    InkPage page;
    page.beginErase(0, {0, 0}, 0.1F);
    page.move(0, {0.2F, 0});
    page.end(0);
    EXPECT_FALSE(page.canUndo());
}

TEST(Ink, ClearCanBeUndoneAndResetCannot) {
    InkPage page;
    draw(page, {{0, 0}, {0.1F, 0}});
    page.clear();
    EXPECT_TRUE(page.empty());
    page.undo();
    EXPECT_FALSE(page.empty());
    page.reset();
    EXPECT_TRUE(page.empty());
    EXPECT_FALSE(page.canUndo());
}

TEST(Ink, UndoStepsAreLimited) {
    InkPage page;
    for (std::size_t i = 0; i < InkPage::kMaxUndo + 20; ++i)
        draw(page, {{0, 0}});
    for (std::size_t i = 0; i < InkPage::kMaxUndo; ++i)
        page.undo();
    EXPECT_FALSE(page.canUndo());
    EXPECT_EQ(page.finished().size(), 20U);
}

TEST(InkMesh, StraightLineHasItsWidth) {
    const InkPoint points[] = {{0, 0}, {100, 0}, {200, 0}};
    const InkMesh mesh = inkMesh(points, 3, 10, 1);
    const auto y = [](const InkVertex& a, const InkVertex& b) { return a.y < b.y; };
    const auto [low, high] = std::minmax_element(mesh.vertices.begin(), mesh.vertices.end(), y);
    EXPECT_NEAR(low->y, -5.5F, 0.1F);
    EXPECT_NEAR(high->y, 5.5F, 0.1F);
    EXPECT_NEAR(solidArea(mesh), 200 * 9 + 2 * 3.1416F * 4.5F * 4.5F, 10);
}

TEST(InkMesh, SharpTurnDoesNotStickOut) {
    const InkPoint points[] = {{0, 0}, {100, 0}, {0, 1}};
    const InkMesh mesh = inkMesh(points, 3, 20, 1);
    for (const InkVertex& v : mesh.vertices) {
        EXPECT_LE(v.x, 110.6F);
        EXPECT_GE(v.x, -10.6F);
    }
}

TEST(InkMesh, WorstPieceFitsIntoShortIndices) {
    std::vector<InkPoint> points;
    for (std::size_t i = 0; i < kInkMeshPoints + 2; ++i)
        points.push_back({i % 2 == 0 ? 0.0F : 50.0F, float(i % 3)}); // a sharp turn at every point
    const InkMesh mesh = inkMesh(points.data(), points.size(), 300, 1);
    EXPECT_LT(mesh.vertices.size(), 65536U);
    for (const std::uint16_t index : mesh.indices)
        ASSERT_LT(index, mesh.vertices.size());
}

TEST(InkMesh, RepeatedPointsMakeNoInvalidCorners) {
    const InkPoint points[] = {{5, 5}, {5, 5}, {5, 5}, {9, 5}, {9, 5}};
    for (const InkVertex& v : inkMesh(points, 5, 4, 1).vertices)
        EXPECT_TRUE(std::isfinite(v.x) && std::isfinite(v.y));
    EXPECT_TRUE(inkMesh(points, 0, 4, 1).vertices.empty());
}
