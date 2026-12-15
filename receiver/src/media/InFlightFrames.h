#pragma once

#include <cstddef>
#include <cstdint>
#include <deque>

namespace yansit::media {

/**
 * Frames handed to the pipeline that have not reached the sink yet, by timestamp. Elements in between can
 * discard a frame without telling anyone: the leaky render queue while drawing stalls, the decoder on a
 * broken picture. The sink then sees a later timestamp first, and the frames it skipped are counted as
 * dropped, so every received frame ends up either drawn or dropped. Timestamps rise strictly and frames never
 * reorder (senders encode without B-frames). Not thread-safe: VideoPipeline guards it with its mutex.
 */
class InFlightFrames {
public:
    /// A frame with [pts] went into the pipeline.
    void push(std::uint64_t pts) { m_pts.push_back(pts); }

    /// The frame with [pts] reached the sink. Returns how many frames before it never will.
    std::uint32_t reached(std::uint64_t pts) {
        std::uint32_t passed = 0;
        while (!m_pts.empty() && m_pts.front() <= pts) {
            m_pts.pop_front();
            ++passed;
        }
        // One of them is this frame (the last one: same timestamp, unless an element rewrote it).
        return passed > 0 ? passed - 1 : 0;
    }

    /// The pipeline is going away with these frames still inside. Returns how many were lost.
    std::uint32_t clear() {
        const auto lost = std::uint32_t(m_pts.size());
        m_pts.clear();
        return lost;
    }

    std::size_t size() const { return m_pts.size(); }

private:
    std::deque<std::uint64_t> m_pts;
};

} // namespace yansit::media
