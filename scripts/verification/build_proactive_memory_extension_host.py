"""Build an isolated real-Application host for proactive/memory extension checks."""
from build_group_chat_g01_host import build_host

if __name__ == "__main__":
    build_host("proactive-memory-extension", (
        "ui/pages/chat/ChatFollowUpDeviceTest.kt",
        "ui/pages/chat/FollowUpPolicyDeviceTest.kt",
        "data/repository/SharedMemoryInstrumentedTest.kt",
        "data/repository/MemoryRelationInstrumentedTest.kt",
        "service/ChatApprovalDeviceTest.kt",
        "service/NaturalDeliveryDeviceTest.kt",
        "ui/pages/chat/NaturalContactDeviceTest.kt",
        "ui/pages/chat/RelationProposalDeviceTest.kt",
        "ui/pages/chat/MemoryBoardDeviceTest.kt",
        "service/WorkerStartupDeviceTest.kt",
        "ui/pages/setting/memory/SharedMemoryUiTest.kt",
        "ui/pages/chat/ProactiveMemoryExtensionDeviceTest.kt",
    ))
