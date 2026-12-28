import QtQuick
import QtQuick.Controls
import Yansit

// Tahtada parmakla kullanım için büyük, yüksek kontrastlı ve ince kenarlıklı buton.
Button {
    id: control

    property bool primary: false
    property bool danger: false
    property string glyph: "" // a ToolIcon name
    property bool compact: false // only the icon
    readonly property color foreground: danger ? Theme.dangerForeground : (primary ? Theme.primaryForeground : Theme.text)

    implicitHeight: Theme.touchTarget
    implicitWidth: compact ? Theme.touchTarget
                 : glyph !== "" ? contentItem.implicitWidth + Theme.space3 * 2
                 : Math.max(Theme.touchTarget * 2.4, contentItem.implicitWidth + Theme.space4 * 2)
    font.family: Theme.fontFamily
    font.pixelSize: Theme.fontLabel
    font.weight: Font.DemiBold

    contentItem: Item {
        // From the full text, not from the row, which may be shortened to the button.
        implicitWidth: (icon.visible ? icon.width : 0) + (label.visible ? label.implicitWidth : 0)
                       + (icon.visible && label.visible ? row.spacing : 0)
        implicitHeight: row.implicitHeight

        Row {
            id: row
            anchors.centerIn: parent
            spacing: Theme.space1

            ToolIcon {
                id: icon
                visible: control.glyph !== ""
                anchors.verticalCenter: parent.verticalCenter
                width: Math.round(36 * Theme.scale)
                height: width
                name: control.glyph
                color: control.foreground
            }

            Text {
                id: label
                visible: !control.compact
                anchors.verticalCenter: parent.verticalCenter
                width: Math.min(implicitWidth, control.availableWidth - (icon.visible ? icon.width + row.spacing : 0))
                text: control.text
                font: control.font
                color: control.foreground
                elide: Text.ElideRight
            }
        }
    }

    background: Rectangle {
        radius: Theme.radius
        color: control.danger ? Theme.danger
                              : (control.primary ? Theme.primary : Theme.surfaceRaised)
        opacity: control.enabled ? (control.down ? 0.78 : 1.0) : 0.4
        border.width: control.visualFocus ? 4 : ((control.primary || control.danger) ? 0 : 1)
        border.color: control.visualFocus ? Theme.primary : Theme.border
    }

    Accessible.role: Accessible.Button
    Accessible.name: control.text
}
