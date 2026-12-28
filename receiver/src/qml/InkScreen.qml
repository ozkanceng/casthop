import QtQuick
import QtQuick.Controls
import QtQuick.Window
import Yansit
import Yansit.Video

// Writing on the shared picture. The video goes on below untouched; "Freeze" covers it with a still copy and the blank
// page with white. Closing goes back to the live picture and keeps the lines until the session ends.
Item {
    id: root

    required property QtObject receiver
    /// The item that shows the video, filling the same area as this one.
    required property Item video
    property string scaling: "fit"
    property bool barHidden: false

    readonly property bool blankPage: canvas.blankPage
    property bool frozen: false

    signal closeRequested
    signal screenshotRequested

    function open() {
        tool = InkCanvas.Pen
        visible = true
    }

    function close() {
        visible = false
        canvas.blankPage = false
        frozen = false
    }

    // The session ended.
    function reset() {
        close()
        canvas.reset()
    }

    function setFrozen(on) {
        if (on) {
            still.shown = shownSize
            still.takenPicture = fitted(shownSize.width, shownSize.height)
            still.takenArea = Qt.rect(0, 0, width, height)
        }
        frozen = on
    }

    visible: false

    // Line widths in units of the picture height: 4, 8 and 15 px on a 1080p board.
    readonly property var penWidths: [0.004, 0.0075, 0.014]
    readonly property var highlighterWidths: [0.022, 0.036, 0.055]
    readonly property var eraserWidths: [0.035, 0.07, 0.13]

    property int tool: InkCanvas.Pen
    property int drawingTool: InkCanvas.Pen
    property int penColor: 0
    property int highlighterColor: 0
    property int penWidth: 1
    property int highlighterWidth: 1
    property int eraserWidth: 1

    readonly property bool highlighting: drawingTool === InkCanvas.Highlighter
    readonly property var palette4: highlighting ? Theme.highlighterColors : Theme.penColors
    readonly property int colorIndex: highlighting ? highlighterColor : penColor
    readonly property int widthIndex: tool === InkCanvas.Eraser ? eraserWidth : (highlighting ? highlighterWidth : penWidth)

    onToolChanged: {
        if (tool !== InkCanvas.Eraser)
            drawingTool = tool
    }

    // Where the picture is, by the same rules as VideoView and media/VideoFit.
    readonly property real dpr: Screen.devicePixelRatio > 0 ? Screen.devicePixelRatio : 1
    readonly property bool turned: receiver.videoRotated
    readonly property size shownSize: turned ? Qt.size(receiver.videoHeight, receiver.videoWidth)
                                             : Qt.size(receiver.videoWidth, receiver.videoHeight)
    readonly property rect pageRect: centered(Math.min(width, height * 16 / 9), Math.min(height, width * 9 / 16))

    function centered(w, h) {
        return Qt.rect((width - w) / 2, (height - h) / 2, w, h)
    }

    function fitted(w, h) {
        if (w <= 0 || h <= 0)
            return Qt.rect(0, 0, width, height)
        const sx = width * dpr / w
        const sy = height * dpr / h
        let scale = scaling === "fill" ? Math.max(sx, sy) : Math.min(sx, sy)
        if (scaling !== "fill" && scale >= 1 && scale <= 1.04 && (!turned || receiver.renderer === "cpu"))
            scale = 1
        return centered(w * scale / dpr, h * scale / dpr)
    }

    Item {
        id: still
        property size shown: Qt.size(0, 0)
        property rect takenPicture: Qt.rect(0, 0, 1, 1)
        property rect takenArea: Qt.rect(0, 0, 1, 1)
        // The copy holds the whole area as it was; it is placed so that its picture fits the area of now.
        readonly property rect picture: root.fitted(shown.width, shown.height)
        readonly property real zoom: picture.height / Math.max(1, takenPicture.height)

        anchors.fill: parent
        visible: root.frozen && !root.blankPage

        Rectangle {
            anchors.fill: parent
            color: Theme.videoBackground
        }

        Loader {
            active: root.frozen
            x: still.picture.x - still.takenPicture.x * still.zoom
            y: still.picture.y - still.takenPicture.y * still.zoom
            width: still.takenArea.width * still.zoom
            height: still.takenArea.height * still.zoom
            sourceComponent: ShaderEffectSource {
                sourceItem: root.video
                sourceRect: still.takenArea
                live: false
            }
        }
    }

    Rectangle {
        anchors.fill: parent
        visible: root.blankPage
        color: Theme.paper
    }

    // One flat layer: a highlighter line that crosses itself does not get darker there.
    InkLayer {
        anchors.fill: parent
        canvas: canvas
        highlighter: true
        layer.enabled: used
        opacity: Theme.highlighterOpacity
    }

    InkLayer {
        anchors.fill: parent
        canvas: canvas
    }

    InkCanvas {
        id: canvas
        anchors.fill: parent
        pictureRect: blankPage ? root.pageRect : (root.frozen ? still.picture : root.fitted(root.shownSize.width, root.shownSize.height))
        tool: root.tool
        color: root.palette4[root.colorIndex]
        lineWidth: root.tool === InkCanvas.Eraser ? root.eraserWidths[root.eraserWidth]
                 : root.tool === InkCanvas.Highlighter ? root.highlighterWidths[root.highlighterWidth]
                 : root.penWidths[root.penWidth]
    }

    Rectangle {
        id: bar
        anchors.horizontalCenter: parent.horizontalCenter
        anchors.bottom: parent.bottom
        anchors.bottomMargin: Theme.space2
        width: groups.width + Theme.space2 * 2
        height: groups.height + Theme.space2 * 2
        radius: Theme.radius
        color: Theme.scrim
        border.width: 1
        border.color: Theme.border
        visible: !root.barHidden

        Accessible.role: Accessible.ToolBar
        Accessible.name: qsTr("Pen")

        // Touches between the buttons do not draw.
        MouseArea {
            anchors.fill: parent
        }

        Flow {
            id: groups
            readonly property real wanted: tools.width + looks.width + actions.width + spacing * 2
            anchors.centerIn: parent
            width: Math.min(wanted, root.width - Theme.space2 * 4)
            spacing: Theme.space3

            Row {
                id: tools
                spacing: Theme.space1

                InkToolButton {
                    glyph: "pen"
                    text: qsTr("Pen")
                    selected: root.tool === InkCanvas.Pen
                    onClicked: root.tool = InkCanvas.Pen
                }
                InkToolButton {
                    glyph: "highlighter"
                    text: qsTr("Highlighter")
                    selected: root.tool === InkCanvas.Highlighter
                    onClicked: root.tool = InkCanvas.Highlighter
                }
                InkToolButton {
                    glyph: "eraser"
                    text: qsTr("Eraser")
                    selected: root.tool === InkCanvas.Eraser
                    onClicked: root.tool = InkCanvas.Eraser
                }
            }

            Row {
                id: looks

                Repeater {
                    model: root.palette4

                    AbstractButton {
                        id: swatch
                        required property int index
                        required property color modelData
                        readonly property bool selected: root.colorIndex === index && root.tool !== InkCanvas.Eraser

                        width: Math.round(72 * Theme.scale)
                        height: Math.round(100 * Theme.scale)
                        onClicked: {
                            if (root.highlighting)
                                root.highlighterColor = index
                            else
                                root.penColor = index
                            root.tool = root.drawingTool // picking a colour means drawing, not erasing
                        }

                        Rectangle {
                            anchors.centerIn: parent
                            width: Math.round(60 * Theme.scale)
                            height: width
                            radius: width / 2
                            color: "transparent"
                            border.width: swatch.selected ? Math.max(2, Math.round(4 * Theme.scale)) : 0
                            border.color: Theme.text
                        }

                        Rectangle {
                            anchors.centerIn: parent
                            width: Math.round(44 * Theme.scale)
                            height: width
                            radius: width / 2
                            color: swatch.modelData
                            border.width: 1
                            border.color: Theme.textMuted
                        }

                        Accessible.role: Accessible.Button
                        Accessible.name: qsTr("Color %1").arg(index + 1)
                        Accessible.checked: selected
                    }
                }

                Repeater {
                    model: 3

                    AbstractButton {
                        id: widthButton
                        required property int index
                        readonly property bool selected: root.widthIndex === index

                        width: Math.round(72 * Theme.scale)
                        height: Math.round(100 * Theme.scale)
                        onClicked: {
                            if (root.tool === InkCanvas.Eraser)
                                root.eraserWidth = index
                            else if (root.highlighting)
                                root.highlighterWidth = index
                            else
                                root.penWidth = index
                        }

                        Rectangle {
                            anchors.centerIn: parent
                            width: Math.round(60 * Theme.scale)
                            height: width
                            radius: Theme.radius
                            color: widthButton.selected ? Theme.primary : "transparent"

                            Rectangle {
                                anchors.centerIn: parent
                                width: Math.round([10, 20, 34][widthButton.index] * Theme.scale)
                                height: width
                                radius: width / 2
                                color: widthButton.selected ? Theme.primaryForeground : Theme.text
                            }
                        }

                        Accessible.role: Accessible.Button
                        Accessible.name: [qsTr("Thin"), qsTr("Medium"), qsTr("Thick")][index]
                        Accessible.checked: selected
                    }
                }
            }

            Row {
                id: actions
                spacing: Theme.space1

                InkToolButton {
                    glyph: "undo"
                    text: qsTr("Undo")
                    enabled: canvas.canUndo
                    onClicked: canvas.undo()
                }
                InkToolButton {
                    glyph: "clear"
                    text: qsTr("Clear")
                    enabled: !canvas.empty
                    onClicked: canvas.clear()
                }
                InkToolButton {
                    glyph: root.frozen ? "live" : "freeze"
                    text: root.frozen ? qsTr("Go live") : qsTr("Freeze")
                    selected: root.frozen
                    enabled: !root.blankPage
                    onClicked: root.setFrozen(!root.frozen)
                }
                InkToolButton {
                    glyph: "page"
                    text: qsTr("Blank page")
                    selected: root.blankPage
                    onClicked: canvas.blankPage = !canvas.blankPage
                }
                InkToolButton {
                    glyph: "camera"
                    text: qsTr("Save")
                    onClicked: root.screenshotRequested()
                }
                InkToolButton {
                    glyph: "close"
                    text: qsTr("Close")
                    onClicked: root.closeRequested()
                }
            }
        }
    }
}
