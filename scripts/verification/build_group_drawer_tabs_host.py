"""Build inline group drawer and standalone group regressions in the isolated host."""
from build_group_chat_g01_host import build_host

if __name__ == "__main__":
    build_host("group-drawer-tabs", (
        "ui/pages/chat/GroupDrawerTabsDeviceTest.kt",
        "ui/pages/chat/GroupChatLifecycleDeviceTest.kt",
    ))
