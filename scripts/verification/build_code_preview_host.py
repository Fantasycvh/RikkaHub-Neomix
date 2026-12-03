"""Build HTML/SVG preview regressions in the isolated Android verification app."""
from build_group_chat_g01_host import build_host


if __name__ == "__main__":
    build_host("code-preview", (
        "ui/components/richtext/CodeBlockPreviewDeviceTest.kt",
    ))
