#pragma once

namespace yansit::media {

/// Where a picture goes on the screen in "fit" mode, in device pixels.
struct VideoRect {
    double x = 0;
    double y = 0;
    double width = 0;
    double height = 0;
};

/// A frame enlarged by no more than this is shown at its own size instead (see fitVideo).
inline constexpr double kPixelExactMaxScale = 1.04;

/**
 * Fits a frameWidth x frameHeight picture into an areaWidth x areaHeight area (device pixels), aspect ratio kept,
 * centered with bars.
 *
 * A frame that fits and would be enlarged only a little (up to kPixelExactMaxScale) is shown at its own size on whole
 * pixels instead: resampling every pixel by a few percent (a 1728x1072 frame on a 1080p board, the encoder's
 * alignment) softens all the text for a gain of a few lines. VideoView.qml applies the same rule.
 */
VideoRect fitVideo(int frameWidth, int frameHeight, double areaWidth, double areaHeight);

} // namespace yansit::media
