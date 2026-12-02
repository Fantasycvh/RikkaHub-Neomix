"""Build G02 generation-parameter and G04 recipient-selection acceptance in the isolated host."""
from build_group_chat_g01_host import build_host

if __name__ == "__main__":
    build_host("group-chat-g02-g04", ("ui/pages/chat/GroupChatSelectionDeviceTest.kt",))
