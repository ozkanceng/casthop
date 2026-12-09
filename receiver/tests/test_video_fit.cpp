#include "media/VideoFit.h"

#include <gtest/gtest.h>

using namespace yansit::media;

namespace {
void expectRect(const VideoRect& r, double x, double y, double w, double h) {
    EXPECT_DOUBLE_EQ(r.x, x);
    EXPECT_DOUBLE_EQ(r.y, y);
    EXPECT_DOUBLE_EQ(r.width, w);
    EXPECT_DOUBLE_EQ(r.height, h);
}
} // namespace

TEST(VideoFit, AlignedFrameIsShownPixelForPixel) {
    // 1080 aligned down to 1072 by the encoder: no 0.75 % resample of the whole picture, 4 px bars instead.
    expectRect(fitVideo(1728, 1072, 1920, 1080), 96, 4, 1728, 1072);
}

TEST(VideoFit, ExactBoardHeightIsOneToOne) {
    expectRect(fitVideo(1728, 1080, 1920, 1080), 96, 0, 1728, 1080);
    expectRect(fitVideo(1920, 1080, 1920, 1080), 0, 0, 1920, 1080);
}

TEST(VideoFit, OddMarginsLandOnWholePixels) {
    const VideoRect r = fitVideo(1727, 1071, 1920, 1080);
    EXPECT_DOUBLE_EQ(r.x, 96);
    EXPECT_DOUBLE_EQ(r.y, 4);
    EXPECT_DOUBLE_EQ(r.width, 1727);
}

TEST(VideoFit, ClearlySmallerFrameIsScaledUp) {
    // 1600x1000 on 1080p: x1.08, beyond the pixel-exact range.
    expectRect(fitVideo(1600, 1000, 1920, 1080), 96, 0, 1728, 1080);
}

TEST(VideoFit, LargerFrameIsScaledDown) {
    expectRect(fitVideo(1920, 1200, 1920, 1080), 96, 0, 1728, 1080);
}

TEST(VideoFit, EmptyInputFillsTheArea) {
    expectRect(fitVideo(0, 0, 1920, 1080), 0, 0, 1920, 1080);
}
