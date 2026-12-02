"""Build scoped MCP and public-memory regression into the isolated real-Application host."""
from build_group_chat_g01_host import build_host

if __name__ == "__main__":
    build_host("group-chat-g06-mcp", (
        "ui/pages/chat/GroupMcpDeviceTest.kt",
        "ui/pages/chat/GroupMemoryToolsDeviceTest.kt",
        "ui/pages/chat/CompanionNextStepsVerificationTest.kt",
    ))
