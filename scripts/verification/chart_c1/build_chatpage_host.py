"""Build full-ChatPage chart acceptance tests into the isolated real-Application debug host only.

ApplicationId is app.androidrik.rikkahub.nativeverification.debug (via -PnativeIsolatedTests=true).
Never touches user-installed release or normal debug packages.
"""
from pathlib import Path
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from build_group_chat_g01_host import build_host


if __name__ == "__main__":
    build_host(
        "chart-full-chatpage",
        ("ui/pages/chat/ChartFullChatPageDeviceTest.kt",),
        offline=False,
    )
