import SwiftUI

/// The icon of a button or card: a system symbol, or the app's own "code on the board".
enum CardIcon: ExpressibleByStringLiteral {
    case symbol(String)
    case boardCode

    init(stringLiteral name: String) { self = .symbol(name) }
}

/// Equally tall for every icon, so that buttons side by side match.
struct CardIconView: View {
    let icon: CardIcon
    @ScaledMetric(relativeTo: .title2) private var size: CGFloat = 30

    var body: some View {
        switch icon {
        case .symbol(let name): Image(systemName: name).frame(height: size)
        case .boardCode: BoardCodeIcon().frame(width: size, height: size)
        }
    }
}

/// The code a board shows: "123" on a screen. The same drawing as ic_board_code.xml in the Android app.
struct BoardCodeIcon: Shape {
    func path(in rect: CGRect) -> Path {
        var screen = Path(roundedRect: CGRect(x: 1.8, y: 3.5, width: 20.4, height: 13.5), cornerRadius: 2.2)
        screen.move(to: CGPoint(x: 12, y: 17))
        screen.addLine(to: CGPoint(x: 12, y: 20.6))
        screen.move(to: CGPoint(x: 8, y: 20.6))
        screen.addLine(to: CGPoint(x: 16, y: 20.6))

        var digits = Path()
        digits.move(to: CGPoint(x: 5.4, y: 8.5))
        digits.addLine(to: CGPoint(x: 6.9, y: 7.5))
        digits.addLine(to: CGPoint(x: 6.9, y: 13))
        digits.move(to: CGPoint(x: 10.3, y: 8.8))
        digits.addCurve(to: CGPoint(x: 13.6, y: 8.9), control1: CGPoint(x: 10.3, y: 7.1), control2: CGPoint(x: 13.6, y: 7.1))
        digits.addCurve(to: CGPoint(x: 10.3, y: 13), control1: CGPoint(x: 13.6, y: 10.3), control2: CGPoint(x: 10.3, y: 11.4))
        digits.addLine(to: CGPoint(x: 13.8, y: 13))
        digits.move(to: CGPoint(x: 16.4, y: 8.1))
        digits.addCurve(to: CGPoint(x: 19.2, y: 8.8), control1: CGPoint(x: 17, y: 7.2), control2: CGPoint(x: 19.2, y: 7.3))
        digits.addCurve(to: CGPoint(x: 17.7, y: 10.1), control1: CGPoint(x: 19.2, y: 9.8), control2: CGPoint(x: 18.3, y: 10.1))
        digits.addCurve(to: CGPoint(x: 19.4, y: 11.6), control1: CGPoint(x: 18.4, y: 10.1), control2: CGPoint(x: 19.4, y: 10.5))
        digits.addCurve(to: CGPoint(x: 16.2, y: 12.3), control1: CGPoint(x: 19.4, y: 13.3), control2: CGPoint(x: 16.9, y: 13.4))

        var icon = screen.strokedPath(StrokeStyle(lineWidth: 1.7, lineCap: .round, lineJoin: .round))
        icon.addPath(digits.strokedPath(StrokeStyle(lineWidth: 1.4, lineCap: .round, lineJoin: .round)))
        let scale = min(rect.width, rect.height) / 24
        return icon.applying(CGAffineTransform(translationX: rect.midX - 12 * scale, y: rect.midY - 12 * scale)
            .scaledBy(x: scale, y: scale))
    }
}

/// The app's name with its icon, in the title bar of the home screen.
struct AppTitle: View {
    @ScaledMetric(relativeTo: .headline) private var size: CGFloat = 28

    var body: some View {
        HStack(spacing: Tokens.space2) {
            Image("Logo")
                .resizable()
                .frame(width: size, height: size)
                .accessibilityHidden(true)
            Text(verbatim: "CastHop")
                .font(.headline)
                .foregroundStyle(Tokens.onSurface)
                .accessibilityAddTraits(.isHeader)
        }
    }
}

/// Decorative: the drawing on a tablet appears, larger, on the board. `MirrorIllustration` in the Android app is the same.
struct MirrorPicture: View {
    private static let size = CGSize(width: 380, height: 176)

    var body: some View {
        Canvas { context, size in
            context.scaleBy(x: size.width / Self.size.width, y: size.width / Self.size.width)
            // Board on its stand.
            device(context, CGRect(x: 180, y: 6, width: 190, height: 130), radius: 14, fill: Tokens.surface, width: 8)
            drawing(context, x: 225, y: 36, scale: 1.15)
            var stand = Path()
            stand.move(to: CGPoint(x: 275, y: 140))
            stand.addLine(to: CGPoint(x: 275, y: 168))
            stand.move(to: CGPoint(x: 235, y: 170))
            stand.addLine(to: CGPoint(x: 315, y: 170))
            context.stroke(stand, with: .color(Tokens.primary), style: round(8))
            // Tablet.
            device(context, CGRect(x: 5, y: 68, width: 104, height: 76), radius: 12, fill: Tokens.primaryContainer, width: 7)
            drawing(context, x: 30, y: 86, scale: 0.62)
            // Radio waves on their way to the board.
            for radius in [22.0, 44.0] {
                var wave = Path()
                wave.addArc(center: CGPoint(x: 109, y: 106), radius: radius,
                            startAngle: .degrees(-44), endAngle: .degrees(44), clockwise: false)
                context.stroke(wave, with: .color(Tokens.brandAmber), style: round(7))
            }
        }
        .aspectRatio(Self.size.width / Self.size.height, contentMode: .fit)
        .accessibilityHidden(true)
    }

    private func round(_ width: CGFloat) -> StrokeStyle { StrokeStyle(lineWidth: width, lineCap: .round, lineJoin: .round) }

    private func device(_ context: GraphicsContext, _ rect: CGRect, radius: CGFloat, fill: Color, width: CGFloat) {
        let outline = Path(roundedRect: rect, cornerRadius: radius)
        context.fill(outline, with: .color(fill))
        context.stroke(outline, with: .color(Tokens.primary), lineWidth: width)
    }

    /// What the teacher drew: a rising line, underlined.
    private func drawing(_ context: GraphicsContext, x: CGFloat, y: CGFloat, scale: CGFloat) {
        var context = context
        context.translateBy(x: x, y: y)
        context.scaleBy(x: scale, y: scale)
        var rise = Path()
        rise.addLines([CGPoint(x: 0, y: 44), CGPoint(x: 26, y: 20), CGPoint(x: 48, y: 32), CGPoint(x: 84, y: 0)])
        context.stroke(rise, with: .color(Tokens.primary), style: round(7))
        var underline = Path()
        underline.addLines([CGPoint(x: 0, y: 62), CGPoint(x: 50, y: 62)])
        context.stroke(underline, with: .color(Tokens.brandAmber), style: round(7))
    }
}
