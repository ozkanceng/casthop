import QtQuick
import QtQuick.Layouts
import Yansit

// The sender is gone while its last picture is still on the board: the picture is dimmed, so nobody takes it for a live
// one, and the board can be used at once instead of waiting for the countdown.
Item {
    id: root

    required property QtObject receiver
    property bool fullScreen: false

    signal exitFullScreenRequested

    readonly property int secondsLeft: receiver.reconnectSecondsLeft
    property int totalSeconds: 1

    onVisibleChanged: {
        if (visible)
            totalSeconds = Math.max(1, secondsLeft)
    }

    Rectangle {
        anchors.fill: parent
        color: Theme.videoBackground
        opacity: 0.6
    }

    // Arkadaki dokunuşları engelle.
    MouseArea {
        anchors.fill: parent
    }

    Rectangle {
        anchors.centerIn: parent
        width: Math.min(parent.width - Theme.space5 * 2, Math.round(1000 * Theme.scale))
        height: content.implicitHeight + Theme.space4 * 2
        radius: Theme.radius
        color: Theme.surface
        border.width: 2
        border.color: Theme.border
        clip: true

        Accessible.role: Accessible.Dialog
        Accessible.name: title.text

        Rectangle {
            anchors.left: parent.left
            anchors.top: parent.top
            height: Math.max(4, Math.round(6 * Theme.scale))
            width: parent.width * Math.min(1, root.secondsLeft / root.totalSeconds)
            color: Theme.warning

            Behavior on width {
                NumberAnimation { duration: 950 }
            }
        }

        ColumnLayout {
            id: content
            anchors.fill: parent
            anchors.margins: Theme.space4
            spacing: Theme.space3

            Text {
                id: title
                text: qsTr("Connection lost")
                color: Theme.text
                wrapMode: Text.WordWrap
                font.family: Theme.fontFamily
                font.pixelSize: Theme.fontTitle
                font.weight: Font.Bold
                Layout.fillWidth: true
            }

            Text {
                text: qsTr("Waiting for %1 to come back. The QR code opens in %2 s.")
                      .arg(root.receiver.senderName).arg(root.secondsLeft)
                color: Theme.textMuted
                wrapMode: Text.WordWrap
                font.family: Theme.fontFamily
                font.pixelSize: Theme.fontBody
                Layout.fillWidth: true
            }

            RowLayout {
                spacing: Theme.space3
                Layout.alignment: Qt.AlignRight

                TouchButton {
                    visible: root.fullScreen
                    text: qsTr("Exit full screen")
                    onClicked: root.exitFullScreenRequested()
                }

                TouchButton {
                    primary: true
                    text: qsTr("End")
                    onClicked: root.receiver.stopSession()
                }
            }
        }
    }
}
