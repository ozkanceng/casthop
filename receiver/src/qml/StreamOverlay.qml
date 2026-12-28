import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Yansit

// Yansıtma sırasında videonun üstü: dokununca bilgi çubuğu ve "Durdur", duraklatma bildirimi, kopma ekranı.
Item {
    id: root

    required property QtObject receiver

    property bool fullScreen: false

    signal screenshotRequested
    signal exitFullScreenRequested

    function showToast(message) {
        toastText.text = message
        toast.visible = true
        toastTimer.restart()
    }

    readonly property string state: receiver.stateName
    readonly property var stats: receiver.stats
    property bool barShown: false

    onVisibleChanged: {
        if (visible)
            showBar()
        else
            barShown = false
    }

    function showBar() {
        barShown = true
        hideTimer.restart()
    }

    Timer {
        id: shotDelay
        interval: 250
        onTriggered: root.screenshotRequested()
    }

    Timer {
        id: hideTimer
        interval: 4000
        onTriggered: root.barShown = false
    }

    MouseArea {
        anchors.fill: parent
        onClicked: root.barShown ? (root.barShown = false) : root.showBar()
    }

    Rectangle {
        id: bar
        anchors.left: parent.left
        anchors.right: parent.right
        anchors.top: parent.top
        anchors.margins: Theme.space2
        height: Theme.touchTarget + Theme.space2 * 2
        radius: Theme.radius
        color: Theme.scrim
        border.width: 1
        border.color: Theme.border
        opacity: root.barShown ? 1 : 0
        visible: opacity > 0

        Behavior on opacity {
            NumberAnimation { duration: 150 }
        }

        RowLayout {
            anchors.fill: parent
            anchors.leftMargin: Theme.space3
            anchors.rightMargin: Theme.space3
            spacing: Theme.space3

            Text {
                text: root.receiver.senderName
                color: Theme.text
                elide: Text.ElideRight
                font.family: Theme.fontFamily
                font.pixelSize: Theme.fontLabel
                font.weight: Font.DemiBold
                Layout.fillWidth: true
            }

            Text {
                // Gecikme deseni ekrandaysa (tools/latency) gerçek uçtan uca ölçüm.
                visible: root.stats.e2eMs !== undefined && root.stats.e2eMs >= 0
                text: qsTr("end-to-end %1 ms (p95 %2)").arg(root.stats.e2eMs).arg(root.stats.e2eP95Ms)
                color: Theme.primary
                font.family: Theme.fontFamily
                font.pixelSize: Theme.fontCaption
                font.weight: Font.DemiBold
            }

            RowLayout {
                visible: root.stats.latencyMs !== undefined && root.stats.latencyMs >= 0
                spacing: Theme.space1

                Rectangle {
                    width: Math.round(12 * Theme.scale)
                    height: width
                    radius: width / 2
                    color: (root.stats.latencyMs || 0) <= 120 ? Theme.success
                         : ((root.stats.latencyMs || 0) <= 250 ? Theme.warning : Theme.danger)
                }

                Text {
                    text: qsTr("%1 ms · %2 Mbps")
                          .arg(root.stats.latencyMs)
                          .arg(((root.stats.bitrateKbps || 0) / 1000).toFixed(1))
                    color: Theme.textMuted
                    font.family: Theme.fontMono
                    font.pixelSize: Theme.fontCaption
                }
            }

            TouchButton {
                text: qsTr("Screenshot")
                onClicked: {
                    // Bilgi çubuğu görüntüye girmesin: gizlenme animasyonundan sonra al.
                    root.barShown = false
                    shotDelay.start()
                }
            }

            TouchButton {
                danger: true
                text: qsTr("Stop mirroring")
                onClicked: root.receiver.stopSession()
            }
        }
    }

    // Duraklatma bildirimi: son kare arkada kalır.
    Rectangle {
        anchors.centerIn: parent
        visible: root.state === "paused"
        width: noticeText.implicitWidth + Theme.space4 * 2
        height: noticeText.implicitHeight + Theme.space3 * 2
        radius: Theme.radius
        color: Theme.scrim
        border.width: 1
        border.color: Theme.border

        Text {
            id: noticeText
            anchors.centerIn: parent
            text: qsTr("Mirroring paused")
            color: Theme.text
            font.family: Theme.fontFamily
            font.pixelSize: Theme.fontTitle
            font.weight: Font.DemiBold
        }
    }

    ReconnectScreen {
        anchors.fill: parent
        visible: root.state === "reconnecting"
        receiver: root.receiver
        fullScreen: root.fullScreen
        onExitFullScreenRequested: root.exitFullScreenRequested()
    }

    // Kısa bildirim (ör. ekran görüntüsü kaydedildi).
    Rectangle {
        id: toast
        visible: false
        anchors.horizontalCenter: parent.horizontalCenter
        anchors.bottom: parent.bottom
        anchors.bottomMargin: Theme.space4
        width: Math.min(parent.width - Theme.space4 * 2, toastText.implicitWidth + Theme.space3 * 2)
        height: toastText.implicitHeight + Theme.space2 * 2
        radius: Theme.radius
        color: Theme.scrim
        border.width: 1
        border.color: Theme.border

        Text {
            id: toastText
            anchors.fill: parent
            anchors.margins: Theme.space2
            color: Theme.text
            wrapMode: Text.WrapAnywhere
            horizontalAlignment: Text.AlignHCenter
            font.family: Theme.fontFamily
            font.pixelSize: Theme.fontLabel
        }

        Timer {
            id: toastTimer
            interval: 4000
            onTriggered: toast.visible = false
        }
    }
}
