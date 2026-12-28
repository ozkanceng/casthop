import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Yansit

ApplicationWindow {
    id: window

    required property bool startFullScreen
    required property QtObject receiver
    required property QtObject settings
    required property QtObject screenshots
    required property QtObject updater

    readonly property string state: receiver.stateName
    readonly property bool showingVideo: state === "streaming" || state === "paused" || state === "reconnecting"

    // A window that comes back from the taskbar is as it was: Qt drops full screen when it minimizes.
    property bool wasFullScreen: startFullScreen
    property bool wasMinimized: false

    function toggleFullScreen() {
        visibility = visibility === Window.FullScreen ? Window.Windowed : Window.FullScreen
    }

    // Something new needs the board, but its window is in the taskbar.
    function bringBack() {
        if (visibility !== Window.Minimized)
            return
        visibility = wasFullScreen ? Window.FullScreen : Window.Windowed
        raise()
        requestActivate()
    }

    onVisibilityChanged: settled.restart()

    // Minimizing passes through "windowed" for a moment on X11, so only a state that lasts counts.
    Timer {
        id: settled
        interval: 200
        onTriggered: {
            if (window.visibility === Window.Minimized || window.visibility === Window.Hidden) {
                window.wasMinimized = true
                return
            }
            if (window.wasMinimized && window.wasFullScreen)
                window.visibility = Window.FullScreen
            window.wasMinimized = false
            window.wasFullScreen = window.visibility === Window.FullScreen
        }
    }

    onStateChanged: {
        if (state === "connecting") // a new session; a sender that only comes back leaves the window alone
            bringBack()
    }

    Connections {
        target: window.receiver
        function onPendingChanged() {
            if (window.receiver.pendingSenderName !== "")
                window.bringBack()
        }
    }

    onShowingVideoChanged: {
        if (showingVideo)
            updateDialog.open = false
    }

    width: 1280
    height: 720
    visible: true
    visibility: startFullScreen ? Window.FullScreen : Window.Windowed
    title: qsTr("CastHop")
    color: Theme.videoBackground

    Binding {
        target: Theme
        property: "dark"
        value: window.settings.theme === "dark"
    }

    Binding {
        target: Theme
        property: "scale"
        value: Math.max(0.5, Math.min(window.width / 1920, window.height / 1080))
    }

    // Video her zaman sahnede durur: GL bağlamı oturum başlamadan hazır olsun.
    Loader {
        id: videoLoader
        anchors.fill: parent
        function load() {
            const view = window.receiver.renderer === "gl" ? "VideoView.qml"
                       : window.receiver.renderer === "cpu" ? "CpuVideoView.qml" : ""
            if (view !== "")
                setSource(view, { receiver: window.receiver, scaling: window.settings.scaling })
        }
        Component.onCompleted: load()
        Connections {
            target: window.receiver
            function onRendererChanged() { videoLoader.load() }
            function onVideoItemStuck() {
                videoLoader.source = "" // the same source again would keep the item
                videoLoader.load()
            }
        }
        Binding {
            target: videoLoader.item
            property: "scaling"
            value: window.settings.scaling
            when: videoLoader.item !== null
        }
    }

    WaitingScreen {
        anchors.fill: parent
        visible: !window.showingVideo
        receiver: window.receiver
        updater: window.updater
        connecting: window.state === "connecting"
        fullScreen: window.visibility === Window.FullScreen
        onToggleFullScreen: window.toggleFullScreen()
        onQuitRequested: Qt.quit()
        onSettingsRequested: settingsPanel.open = true
        onUpdateRequested: updateDialog.open = true
    }

    StreamOverlay {
        id: streamOverlay
        anchors.fill: parent
        visible: window.showingVideo
        receiver: window.receiver
        fullScreen: window.visibility === Window.FullScreen
        video: videoLoader
        scaling: window.settings.scaling
        onToggleFullScreenRequested: window.toggleFullScreen()
        onMinimizeRequested: window.visibility = Window.Minimized
        onScreenshotRequested: {
            const path = window.screenshots.save(window)
            streamOverlay.showToast(path !== "" ? qsTr("Screenshot saved: %1").arg(path) : qsTr("Screenshot could not be saved"))
        }
    }

    SettingsPanel {
        id: settingsPanel
        anchors.fill: parent
        receiver: window.receiver
        settings: window.settings
        updater: window.updater
        onUpdateRequested: updateDialog.open = true
    }

    UpdateDialog {
        id: updateDialog
        anchors.fill: parent
        updater: window.updater
    }

    ApprovalDialog {
        anchors.fill: parent
        receiver: window.receiver
    }
}
