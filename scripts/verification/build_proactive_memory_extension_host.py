"""Build an isolated real-Application host for proactive/memory extension checks."""
from build_group_chat_g01_host import build_host

if __name__ == "__main__":
    build_host("proactive-memory-extension", ("ui/pages/chat/ProactiveMemoryExtensionDeviceTest.kt",))
