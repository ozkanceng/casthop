#include "media/VideoFit.h"

#include <algorithm>
#include <cmath>

namespace yansit::media {

VideoRect fitVideo(int frameWidth, int frameHeight, double areaWidth, double areaHeight) {
    if (frameWidth <= 0 || frameHeight <= 0 || areaWidth <= 0 || areaHeight <= 0)
        return {0, 0, std::max(areaWidth, 0.0), std::max(areaHeight, 0.0)};
    const double scale = std::min(areaWidth / frameWidth, areaHeight / frameHeight);
    if (scale >= 1.0 && scale <= kPixelExactMaxScale) {
        return {std::floor((areaWidth - frameWidth) / 2), std::floor((areaHeight - frameHeight) / 2),
                static_cast<double>(frameWidth), static_cast<double>(frameHeight)};
    }
    const double width = frameWidth * scale;
    const double height = frameHeight * scale;
    return {(areaWidth - width) / 2, (areaHeight - height) / 2, width, height};
}

} // namespace yansit::media
