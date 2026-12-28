#include "media/InkStrokes.h"

#include <algorithm>
#include <cmath>
#include <numbers>
#include <utility>

namespace yansit::media {

namespace {

/// Closer points are finger tremble (1.6 px on a 1080p board).
constexpr float kMinStep = 0.0015F;
/// Distance between the smoothed points; also how exactly the eraser cuts.
constexpr float kCurveStep = 0.004F;
/// Far beyond any board; a jump of a broken touch driver must not become millions of points.
constexpr int kMaxCurveSteps = 1000;

InkPoint operator+(InkPoint a, InkPoint b) { return {a.x + b.x, a.y + b.y}; }
InkPoint operator-(InkPoint a, InkPoint b) { return {a.x - b.x, a.y - b.y}; }
InkPoint operator*(InkPoint a, float f) { return {a.x * f, a.y * f}; }
float dot(InkPoint a, InkPoint b) { return a.x * b.x + a.y * b.y; }
float length(InkPoint a) { return std::hypot(a.x, a.y); }
InkPoint middle(InkPoint a, InkPoint b) { return (a + b) * 0.5F; }

int stepsFor(float distance) { return std::clamp(int(std::ceil(distance / kCurveStep)), 1, kMaxCurveSteps); }

/// Appends the curve from the last point to `to`, pulled towards `control`.
void appendCurve(std::vector<InkPoint>& points, InkPoint control, InkPoint to) {
    const InkPoint from = points.back();
    const int steps = stepsFor(length(control - from) + length(to - control));
    for (int i = 1; i <= steps; ++i) {
        const float t = float(i) / float(steps);
        const float u = 1 - t;
        points.push_back(from * (u * u) + control * (2 * u * t) + to * (t * t));
    }
}

/// Squared distance from `p` to the line piece a-b.
float distanceSquared(InkPoint p, InkPoint a, InkPoint b) {
    const InkPoint ab = b - a;
    const float len2 = dot(ab, ab);
    const float t = len2 > 0 ? std::clamp(dot(p - a, ab) / len2, 0.0F, 1.0F) : 0.0F;
    const InkPoint d = p - (a + ab * t);
    return dot(d, d);
}

template <typename List>
auto findFinger(List& list, int finger) {
    return std::find_if(list.begin(), list.end(), [finger](const auto& entry) { return entry.finger == finger; });
}

} // namespace

void InkPage::begin(int finger, InkPoint at, float width, std::uint32_t color, bool highlighter) {
    end(finger); // a lost release
    auto stroke = std::make_shared<InkStroke>();
    stroke->points.push_back(at);
    stroke->tail = at;
    stroke->live = true;
    stroke->width = width;
    stroke->color = color;
    stroke->highlighter = highlighter;
    m_live.push_back({finger, std::move(stroke), at});
}

void InkPage::beginErase(int finger, InkPoint at, float width) {
    end(finger);
    m_erasers.push_back({finger, at, width, false});
    erase(m_erasers.back(), at);
}

void InkPage::move(int finger, InkPoint to) {
    if (const auto live = findFinger(m_live, finger); live != m_live.end()) {
        InkStroke& stroke = *live->stroke;
        if (length(to - stroke.tail) < kMinStep)
            return;
        // The curve runs through the middles of the raw points, which are its control points: no corners, and the
        // straight tail keeps the line under the finger.
        appendCurve(stroke.points, stroke.tail, middle(stroke.tail, to));
        stroke.tail = to;
        return;
    }
    if (const auto eraser = findFinger(m_erasers, finger); eraser != m_erasers.end())
        erase(*eraser, to);
}

void InkPage::end(int finger) {
    if (const auto live = findFinger(m_live, finger); live != m_live.end()) {
        InkStroke& stroke = *live->stroke;
        if (length(stroke.tail - stroke.points.back()) > 0)
            appendCurve(stroke.points, middle(stroke.points.back(), stroke.tail), stroke.tail);
        stroke.live = false;
        remember();
        m_strokes.push_back(std::move(live->stroke));
        m_live.erase(live);
    }
    if (const auto eraser = findFinger(m_erasers, finger); eraser != m_erasers.end())
        m_erasers.erase(eraser);
}

void InkPage::cancel(int finger) {
    if (const auto live = findFinger(m_live, finger); live != m_live.end())
        m_live.erase(live);
    end(finger); // what an eraser already took stays gone; undo brings it back
}

void InkPage::undo() {
    if (m_undo.empty())
        return;
    m_strokes = std::move(m_undo.back());
    m_undo.pop_back();
    for (Eraser& eraser : m_erasers)
        eraser.changed = false; // a wipe that goes on is a new step
}

void InkPage::clear() {
    m_live.clear();
    if (m_strokes.empty())
        return;
    remember();
    m_strokes.clear();
}

void InkPage::reset() {
    m_strokes.clear();
    m_live.clear();
    m_erasers.clear();
    m_undo.clear();
}

InkPage::Strokes InkPage::visible() const {
    Strokes all = m_strokes;
    for (const Live& live : m_live)
        all.push_back(live.stroke);
    return all;
}

void InkPage::remember() {
    if (m_undo.size() == kMaxUndo)
        m_undo.erase(m_undo.begin());
    m_undo.push_back(m_strokes);
}

void InkPage::erase(Eraser& eraser, InkPoint to) {
    const InkPoint from = std::exchange(eraser.at, to);
    Strokes left;
    bool changed = false;
    for (const auto& stroke : m_strokes) {
        const float reach = (eraser.width + stroke->width) / 2;
        const auto hit = [&](InkPoint p) { return distanceSquared(p, from, to) < reach * reach; };
        if (std::none_of(stroke->points.begin(), stroke->points.end(), hit)) {
            left.push_back(stroke);
            continue;
        }
        changed = true;
        std::shared_ptr<InkStroke> piece;
        for (const InkPoint p : stroke->points) {
            if (hit(p)) {
                piece.reset();
                continue;
            }
            if (!piece) {
                piece = std::make_shared<InkStroke>();
                piece->width = stroke->width;
                piece->color = stroke->color;
                piece->highlighter = stroke->highlighter;
                left.push_back(piece);
            }
            piece->points.push_back(p);
        }
    }
    if (!changed)
        return;
    if (!eraser.changed) {
        eraser.changed = true;
        remember();
    }
    m_strokes = std::move(left);
}

namespace {

class MeshBuilder {
public:
    MeshBuilder(float width, float feather)
        : m_outer((width + feather) / 2), m_inner(std::max(0.0F, (width - feather) / 2)) {
        // Enough corners that the flat sides stay below a quarter of a pixel.
        m_corners = std::clamp(int(std::ceil(std::numbers::pi_v<float> * std::sqrt(2 * m_outer))), 8, 40);
    }

    void disc(InkPoint c) {
        const std::uint16_t center = add(c, 1);
        for (int i = 0; i < m_corners; ++i) {
            const float angle = 2 * std::numbers::pi_v<float> * float(i) / float(m_corners);
            const InkPoint direction{std::cos(angle), std::sin(angle)};
            add(c + direction * m_inner, 1);
            add(c + direction * m_outer, 0);
        }
        for (int i = 0; i < m_corners; ++i) {
            const auto a = std::uint16_t(center + 1 + 2 * i);
            const auto b = std::uint16_t(center + 1 + 2 * ((i + 1) % m_corners));
            triangle(center, a, b);
            quad(a, b);
        }
    }

    /// Four corners across the line; `normal` is longer than 1 in a bend, so the line keeps its width there.
    void row(InkPoint p, InkPoint normal, bool connect) {
        const std::uint16_t first = add(p - normal * m_outer, 0);
        add(p - normal * m_inner, 1);
        add(p + normal * m_inner, 1);
        add(p + normal * m_outer, 0);
        if (!connect)
            return;
        for (int i = 0; i < 3; ++i) {
            const auto now = std::uint16_t(first + i);
            const auto before = std::uint16_t(now - 4);
            triangle(before, std::uint16_t(before + 1), now);
            triangle(now, std::uint16_t(before + 1), std::uint16_t(now + 1));
        }
    }

    InkMesh take() { return std::move(m_mesh); }

private:
    std::uint16_t add(InkPoint p, float alpha) {
        m_mesh.vertices.push_back({p.x, p.y, alpha});
        return std::uint16_t(m_mesh.vertices.size() - 1);
    }
    void triangle(std::uint16_t a, std::uint16_t b, std::uint16_t c) { m_mesh.indices.insert(m_mesh.indices.end(), {a, b, c}); }
    /// Between two neighbouring (inner, outer) pairs of a disc.
    void quad(std::uint16_t a, std::uint16_t b) {
        triangle(a, std::uint16_t(a + 1), b);
        triangle(b, std::uint16_t(a + 1), std::uint16_t(b + 1));
    }

    float m_outer;
    float m_inner;
    int m_corners;
    InkMesh m_mesh;
};

} // namespace

InkMesh inkMesh(const InkPoint* points, std::size_t count, float width, float feather) {
    /// cos 37°: a sharper bend gets a round corner instead of a mitre, which would stick out.
    constexpr float kSharpBend = 0.8F;

    MeshBuilder mesh(width, feather);
    std::vector<InkPoint> path;
    path.reserve(count);
    for (std::size_t i = 0; i < count; ++i)
        if (path.empty() || length(points[i] - path.back()) > 0.01F)
            path.push_back(points[i]);
    if (path.empty())
        return {};
    mesh.disc(path.front());
    if (path.size() == 1)
        return mesh.take();

    const auto normalAfter = [&path](std::size_t i) {
        const InkPoint d = path[i + 1] - path[i];
        const float len = length(d);
        return InkPoint{-d.y / len, d.x / len};
    };
    InkPoint normal = normalAfter(0);
    mesh.row(path.front(), normal, false);
    for (std::size_t i = 1; i + 1 < path.size(); ++i) {
        const InkPoint next = normalAfter(i);
        const float bend = dot(normal, next);
        if (bend >= kSharpBend) {
            mesh.row(path[i], (normal + next) * (1 / (1 + bend)), true);
        } else {
            mesh.row(path[i], normal, true);
            mesh.disc(path[i]);
            mesh.row(path[i], next, false);
        }
        normal = next;
    }
    mesh.row(path.back(), normal, true);
    mesh.disc(path.back());
    return mesh.take();
}

} // namespace yansit::media
