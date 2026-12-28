import QtQuick
import QtQuick.Controls
import Yansit

// A button of the pen bar: icon over a short caption, filled while its tool or mode is on.
Button {
    id: control

    property string glyph: ""
    property bool selected: false
    readonly property color foreground: selected ? Theme.primaryForeground : Theme.text

    implicitHeight: Math.round(100 * Theme.scale)
    implicitWidth: Math.max(Math.round(100 * Theme.scale), caption.implicitWidth + Theme.space1 * 2)
    padding: 0
    font.family: Theme.fontFamily
    font.pixelSize: Theme.fontCaption
    font.weight: Font.DemiBold

    contentItem: Item {
        opacity: control.enabled ? 1 : 0.4

        Column {
            anchors.centerIn: parent
            spacing: Math.round(4 * Theme.scale)

            ToolIcon {
                anchors.horizontalCenter: parent.horizontalCenter
                width: Math.round(40 * Theme.scale)
                height: width
                name: control.glyph
                color: control.foreground
            }

            Text {
                id: caption
                anchors.horizontalCenter: parent.horizontalCenter
                text: control.text
                font: control.font
                color: control.foreground
            }
        }
    }

    background: Rectangle {
        radius: Theme.radius
        color: control.selected ? Theme.primary : Theme.surfaceRaised
        opacity: control.down ? 0.78 : 1
        border.width: control.visualFocus ? 4 : (control.selected ? 0 : 1)
        border.color: control.visualFocus ? Theme.primary : Theme.border
    }

    Accessible.role: Accessible.Button
    Accessible.name: control.text
    Accessible.checked: control.selected
}
