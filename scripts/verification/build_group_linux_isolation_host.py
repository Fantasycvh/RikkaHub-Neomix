"""Probe WebView support inside a disposable isolated UID; no guest image or model entry."""
from build_group_chat_g01_host import build_host

if __name__ == "__main__":
    build_host("group-linux-isolation", ("ui/pages/chat/GroupLinuxIsolationDeviceTest.kt",),
               '<service android:name="app.androidrik.rikkahub.ui.pages.chat.GroupLinuxIsolationProbeService" '
               'android:isolatedProcess="true" android:exported="false" android:process=":linux_isolation_probe" />')
