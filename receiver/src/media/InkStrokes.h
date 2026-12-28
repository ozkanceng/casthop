#pragma once

#include <cstddef>
#include <cstdint>
#include <memory>
#include <vector>

namespace yansit::media {

struct InkPoint {
    float x = 0;
    float y = 0;
};

/**
 * One line drawn on the board. Coordinates are relative to the centre of the shown picture and in units of its height,
 * and so is the width: the line stays on the same spot of the picture when the window changes size.
 */
struct InkStroke {
    std::vector<InkPoint> points; ///< Smoothed; points already here never change, new ones are appended.
    InkPoint tail;                ///< Where the finger is now, ahead of the last smoothed point.
    bool live = false;            ///< Still being drawn: `tail` belongs to the line.
    float width = 0;
    std::uint32_t color = 0xFF000000; ///< 0xAARRGGBB
    bool highlighter = false;
};

/// The lines of one page (over the picture, or on the blank page) with undo. Several fingers can draw at once.
class InkPage {
public:
    using Strokes = std::vector<std::shared_ptr<const InkStroke>>;

    static constexpr std::size_t kMaxUndo = 100;

    void begin(int finger, InkPoint at, float width, std::uint32_t color, bool highlighter);
    void beginErase(int finger, InkPoint at, float width);
    void move(int finger, InkPoint to);
    void end(int finger);
    /// The system took the finger away (a gesture, a dialog): what it drew so far is not kept.
    void cancel(int finger);

    void undo();
    void clear();
    /// Forgets the lines and the undo steps.
    void reset();

    bool canUndo() const { return !m_undo.empty(); }
    bool empty() const { return m_strokes.empty() && m_live.empty(); }
    /// Finished lines, then the ones being drawn, in drawing order.
    Strokes visible() const;
    const Strokes& finished() const { return m_strokes; }

private:
    struct Live {
        int finger = 0;
        std::shared_ptr<InkStroke> stroke;
        InkPoint previous; ///< Last raw point before the tail.
    };
    struct Eraser {
        int finger = 0;
        InkPoint at;
        float width = 0;
        bool changed = false; ///< One wipe is one undo step.
    };

    void remember();
    void erase(Eraser& eraser, InkPoint to);

    Strokes m_strokes;
    std::vector<Live> m_live;
    std::vector<Eraser> m_erasers;
    std::vector<Strokes> m_undo;
};

/// A corner of the triangles that draw a line. `alpha` fades to 0 over the outermost pixel, which smooths the edge
/// without multisampling the window (and so the video).
struct InkVertex {
    float x = 0;
    float y = 0;
    float alpha = 0;
};

struct InkMesh {
    std::vector<InkVertex> vertices;
    std::vector<std::uint16_t> indices; ///< Triangles.
};

/// A longer line is drawn in pieces: the indices stay 16-bit, and drawing on only rebuilds the last piece.
inline constexpr std::size_t kInkMeshPoints = 256;

/// Triangles for a line through `count` points with round ends and corners. All values in pixels; `count` may be at
/// most kInkMeshPoints + 2.
InkMesh inkMesh(const InkPoint* points, std::size_t count, float width, float feather);

} // namespace yansit::media
