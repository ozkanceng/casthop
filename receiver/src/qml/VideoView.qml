import QtQuick
import org.freedesktop.gstreamer.Qt6GLVideoItem

// qml6glsink'in çizdiği yüzey. Yalnız GL video kullanılabilirken Main.qml'deki Loader yükler.
// "fit": en-boy korunur, kenar boşluklu. "fill": ekranı doldurur, taşan kenarlar kırpılır.
Item {
    id: root

    required property QtObject receiver
    property string scaling: "fit"

    readonly property real videoAspect: receiver.videoWidth > 0 && receiver.videoHeight > 0
                                        ? receiver.videoWidth / receiver.videoHeight : width / Math.max(height, 1)
    readonly property bool fill: scaling === "fill"

    // A ROTATED picture (PROTOCOL.md §11) arrives turned 90° clockwise: the item gets the turned box and turns back.
    readonly property bool turned: receiver.videoRotated
    readonly property real shownAspect: turned ? 1 / videoAspect : videoAspect
    readonly property real boxWidth: fill ? Math.max(width, height * shownAspect) : width
    readonly property real boxHeight: fill ? Math.max(height, width / shownAspect) : height

    // Same rule as media/VideoFit (fitVideo, used by the CPU renderer): a frame that fits and would be enlarged by at
    // most 4 % (1728x1072 on a 1080p board) is shown at its own size on whole device pixels; resampling the whole
    // picture by a few percent softens all the text.
    readonly property real dpr: Screen.devicePixelRatio > 0 ? Screen.devicePixelRatio : 1
    readonly property real fitScale: receiver.videoWidth > 0 && receiver.videoHeight > 0
                                     ? Math.min(width * dpr / receiver.videoWidth, height * dpr / receiver.videoHeight) : 0
    readonly property bool pixelExact: !fill && !turned && fitScale >= 1 && fitScale <= 1.04

    clip: true

    GstGLQt6VideoItem {
        id: video
        // Without input: a touch that reaches this item while no pipeline is running (after a lost connection) leaves
        // its mutex locked in GStreamer 1.22 (Qt6GLVideoItem::touchEvent), and the next frame freezes the window.
        enabled: false
        // Centered (the turned item turns about its center); pixel-exact frames on whole device pixels.
        x: root.pixelExact ? Math.floor((root.width * root.dpr - root.receiver.videoWidth) / 2) / root.dpr
                           : (root.width - width) / 2
        y: root.pixelExact ? Math.floor((root.height * root.dpr - root.receiver.videoHeight) / 2) / root.dpr
                           : (root.height - height) / 2
        // Doldurmada video kutusu ekranı kaplayacak kadar büyütülür; en-boy oranı korunur (bozulma yok).
        width: root.pixelExact ? root.receiver.videoWidth / root.dpr : root.turned ? root.boxHeight : root.boxWidth
        height: root.pixelExact ? root.receiver.videoHeight / root.dpr : root.turned ? root.boxWidth : root.boxHeight
        rotation: root.turned ? -90 : 0
        Component.onCompleted: root.receiver.setVideoItem(video)
    }
}
