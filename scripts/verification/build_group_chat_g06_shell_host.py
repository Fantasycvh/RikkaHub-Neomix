"""Build real isolated-UID group Shell acceptance and file/skill regressions."""
from build_group_chat_g01_host import build_host

if __name__ == "__main__":
    build_host("group-chat-g06-shell", (
        "ui/pages/chat/GroupShellDeviceTest.kt",
        "ui/pages/chat/GroupSkillDeviceTest.kt",
        "ui/pages/chat/GroupWorkspaceDeviceTest.kt",
    ))
