"""Build Package 1 + Package 2 isolated device verification tests into the debug host."""
from build_group_chat_g01_host import build_host


if __name__ == "__main__":
    build_host(
        "cards-and-quote",
        (
            "ui/components/richtext/CodeBlockPreviewDeviceTest.kt",
            "ui/components/richtext/SelectionQuoteDeviceTest.kt",
            "ui/components/cards/ChatCardDeviceTest.kt",
        ),
    )
