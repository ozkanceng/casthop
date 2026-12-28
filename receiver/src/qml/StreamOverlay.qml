import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Yansit

// Yansıtma sırasında videonun üstü: dokununca bilgi çubuğu ve "Durdur", duraklatma bildirimi, kopma ekranı.
Item {
    id: root

    required property QtObject receiver
    required property Item video

    property bool fullScreen: false
    property string scaling: "fit"

    signal screenshotRequested
    signal toggleFullScreenRequested
    signal minimizeRequested

    function showToast(message) {
        toastText.text = message
        toast.visible = true
        toastTimer.restart()
    }

    readonly property string state: receiver.stateName
    readonly property var stats: receiver.stats
    property bool barShown: false

    onVisibleChanged: {
        if (visible) {
            showBar()
        } else {
            barShown = false
            shotDelay.stop()
            ink.barHidden = false
            ink.reset()
        }
    }

    function showBar() {
        barShown = true
        hideTimer.restart()
    }

    // Bilgi ve kalem çubuğu görüntüye girmesin: gizlenme animasyonundan sonra al.
    function takeScreenshot() {
        barShown = false
        toast.visible = false
        ink.barHidden = true
        shotDelay.start()
    }

    Timer {
        id: shotDelay
        interval: 250
        onTriggered: {
            root.screenshotRequested()
            ink.barHidden = false
        }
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

    InkScreen {
        id: ink
        anchors.fill: parent
        receiver: root.receiver
        video: root.video
        scaling: root.scaling
        onScreenshotRequested: root.takeScreenshot()
        onCloseRequested: {
            close()
            root.showBar()
        }
    }

    Rectangle {
        id: bar
        readonly property bool compact: width < 1700 * Theme.scale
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

            RowLayout {
                spacing: Theme.space2

                TouchButton {
                    primary: true
                    compact: bar.compact
                    glyph: "pen"
                    text: qsTr("Pen")
                    onClicked: {
                        root.barShown = false
                        ink.open()
                    }
                }

                TouchButton {
                    compact: bar.compact
                    glyph: "camera"
                    text: qsTr("Screenshot")
                    onClicked: root.takeScreenshot()
                }

                TouchButton {
                    compact: bar.compact
                    glyph: root.fullScreen ? "exitFullScreen" : "fullScreen"
                    text: root.fullScreen ? qsTr("Exit full screen") : qsTr("Full screen")
                    onClicked: root.toggleFullScreenRequested()
                }

                TouchButton {
                    compact: bar.compact
                    glyph: "minimize"
                    text: qsTr("Minimize")
                    onClicked: root.minimizeRequested()
                }

                TouchButton {
                    danger: true
                    compact: bar.compact
                    glyph: "stop"
                    text: qsTr("Stop mirroring")
                    onClicked: root.receiver.stopSession()
                }
            }
        }
    }

    // Duraklatma bildirimi: son kare arkada kalır.
    Rectangle {
        anchors.centerIn: parent
        visible: root.state === "paused" && !ink.frozen && !ink.blankPage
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
        onExitFullScreenRequested: root.toggleFullScreenRequested()
    }

    // Kısa bildirim (ör. ekran görüntüsü kaydedildi).
    Rectangle {
        id: toast
        visible: false
        anchors.horizontalCenter: parent.horizontalCenter
        anchors.bottom: parent.bottom
        anchors.bottomMargin: Theme.space4 + (ink.visible ? Math.round(140 * Theme.scale) : 0)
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
