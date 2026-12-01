"""Build G02 and G01/V02 regressions in the disposable real-Application host."""
from build_group_chat_g01_host import build_host


if __name__ == "__main__":
    build_host("group-chat-g02", (
        "ui/pages/chat/GroupChatParametersDeviceTest.kt",
        "ui/pages/chat/GroupChatDeviceAcceptanceTest.kt",
        "ui/pages/chat/GroupChatLifecycleDeviceTest.kt",
        "ui/pages/chat/CompanionNextStepsVerificationTest.kt",
        "data/db/migrations/Migration_86_87_Test.kt",
    ))
