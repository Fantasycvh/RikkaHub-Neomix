"""Build group skill isolation acceptance into the separate test application."""
from build_group_chat_g01_host import build_host

if __name__ == "__main__":
    build_host("group-chat-g06-skills", (
        "ui/pages/chat/GroupSkillDeviceTest.kt",
        "ui/pages/chat/GroupMcpDeviceTest.kt",
    ))
