"""Build G03 and group regression tests in the isolated real-Application host."""
from build_group_chat_g01_host import build_host

if __name__ == "__main__":
    build_host("group-chat-g03", (
        "ui/pages/chat/GroupChatCompressionDeviceTest.kt",
        "ui/pages/chat/GroupChatParametersDeviceTest.kt",
        "ui/pages/chat/CompanionNextStepsVerificationTest.kt",
    ))
