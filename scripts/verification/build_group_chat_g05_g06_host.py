"""Build public group-memory / scoped built-in-tool and archive/backup/LAN acceptance."""
from build_group_chat_g01_host import build_host

if __name__ == "__main__":
    build_host("group-chat-g05-g06", (
        "ui/pages/chat/GroupMemoryToolsDeviceTest.kt",
        "ui/pages/chat/CompanionNextStepsVerificationTest.kt",
        "ui/pages/chat/GroupChatSelectionDeviceTest.kt",
    ))
