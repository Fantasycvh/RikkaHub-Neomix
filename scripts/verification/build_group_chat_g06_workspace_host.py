"""Build independent group files and real backup/skill/MCP regressions into the isolated host."""
from build_group_chat_g01_host import build_host

if __name__ == "__main__":
    build_host("group-chat-g06-workspace", (
        "ui/pages/chat/GroupWorkspaceDeviceTest.kt",
        "ui/pages/chat/GroupSkillDeviceTest.kt",
        "ui/pages/chat/GroupMcpDeviceTest.kt",
        "ui/pages/chat/CompanionNextStepsVerificationTest.kt",
    ))
