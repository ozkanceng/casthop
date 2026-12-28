import QtQuick

// Line icons drawn from paths on a 24x24 grid: sharp at every size, no image files and no SVG module.
Canvas {
    id: root

    property string name: ""
    property color color: "black"

    readonly property var paths: ({
        "pen": "M4 20 L5 16 L16 5 L19 8 L8 19 Z M13.5 7.5 L16.5 10.5",
        "highlighter": "M8 13 L15 4 L20 8 L13 17 Z M8 13 L6 17 L9 19 L13 17 M3 21.5 L21 21.5",
        "eraser": "M9 19 L3.5 13.5 L13 4 L20 11 L12 19 Z M8 9 L15 16 M9 19 L21 19",
        "undo": "M8 5 L4 9 L8 13 M4 9 L14.5 9 C21.5 9 21.5 19 14.5 19 L9 19",
        "clear": "M4 7 L20 7 M9 7 L9 4 L15 4 L15 7 M6 7 L7 20 L17 20 L18 7 M10 11 L10 16 M14 11 L14 16",
        "freeze": "M12 3 L12 21 M4.2 7.5 L19.8 16.5 M4.2 16.5 L19.8 7.5 M9.5 4 L12 6.5 L14.5 4 M9.5 20 L12 17.5 L14.5 20",
        "live": "M8 5 L19 12 L8 19 Z",
        "page": "M6 3 L14 3 L19 8 L19 21 L6 21 Z M14 3 L14 8 L19 8",
        "camera": "M3 8 L8 8 L10 5 L14 5 L16 8 L21 8 L21 19 L3 19 Z M12 10 C16.6 10 16.6 16.5 12 16.5 C7.4 16.5 7.4 10 12 10",
        "exitFullScreen": "M9 4 L9 9 L4 9 M15 4 L15 9 L20 9 M9 20 L9 15 L4 15 M15 20 L15 15 L20 15",
        "fullScreen": "M4 9 L4 4 L9 4 M20 9 L20 4 L15 4 M4 15 L4 20 L9 20 M20 15 L20 20 L15 20",
        "minimize": "M5 19 L19 19",
        "stop": "M6 6 L18 6 L18 18 L6 18 Z",
        "close": "M6 6 L18 18 M18 6 L6 18"
    })

    onNameChanged: requestPaint()
    onColorChanged: requestPaint()

    onPaint: {
        const ctx = getContext("2d")
        ctx.reset()
        const path = paths[name]
        if (path === undefined || width <= 0)
            return
        ctx.scale(width / 24, height / 24)
        ctx.strokeStyle = color
        ctx.lineWidth = 2
        ctx.lineCap = "round"
        ctx.lineJoin = "round"
        ctx.path = path
        ctx.stroke()
    }
}
