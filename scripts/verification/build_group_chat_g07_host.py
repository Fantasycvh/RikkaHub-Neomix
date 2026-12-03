"""Build G07 bounded round-robin and moderated discussion acceptance in the isolated host."""
from build_group_chat_g01_host import build_host

if __name__ == "__main__":
    build_host("group-chat-g07", ("ui/pages/chat/GroupDiscussionDeviceTest.kt",))
