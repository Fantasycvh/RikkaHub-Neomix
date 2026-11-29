"""Reproduce the bundled API tokenizer and independent golden vectors.

python -m pip install tokenizers==0.23.1
python scripts/prepare_deepseek_tokenizer.py /path/to/official/tokenizer.json

Source: https://api-docs.deepseek.com/zh-cn/quick_start/token_usage/
ZIP: https://cdn.deepseek.com/api-docs/deepseek_v4_tokenizer.zip
No provider request or user data is needed. Run manually when updating resources.
"""
import gzip
import hashlib
import json
from pathlib import Path
import random
import sys

from tokenizers import Tokenizer

ROOT = Path(__file__).resolve().parents[1]
SHA256 = "89085f12ef79460ac5f66d1119325ddfc694b4ab209d80bbd81d35f081dc9614"


def main():
    source = Path(sys.argv[1])
    raw = source.read_bytes()
    if hashlib.sha256(raw).hexdigest() != SHA256:
        raise SystemExit("Official tokenizer changed: review semantics and update the pinned hash first")
    target = ROOT / "common/src/main/resources/tokenizer/deepseek_api.tokenizer.json.gz"
    target.write_bytes(gzip.compress(raw, mtime=0))
    tokenizer = Tokenizer.from_file(str(source))
    reference_dir = ROOT / "common/src/test/resources/tokenizer"
    old = json.loads((reference_dir / "cl100k_reference.json").read_text("utf-8"))
    texts = [entry["text"] for entry in old["vectors"]]
    texts += [
        "Hello!", "你好，世界！", "<think>foo</think>",
        "<｜begin▁of▁sentence｜>Hello<｜end▁of▁sentence｜>",
        " ".join(token["content"] for token in json.loads(raw)["added_tokens"]),
        "a\u0301 e\u0308 中文 日本語 カタカナ 𠀀 𝒜",
        "カナ・かな゛゜ゟ゠カナ\u3040\u3097\u3098かな",
        "\u200b\u200c\x00\x01\u001c\u001f\u0085x", "a" * 1000,
        "中文没有空格的一长段文本" * 300, " " * 300, "\r\n" * 100,
    ]
    rng = random.Random(42)
    alphabet = list("abXYZ09 ，中文漢语かなカナ가☆!?_<>/\r\n\t\u00a0\u3000\u2003\u200b\u200d\u0301\u001c\x00")
    alphabet += ["😀", "🧑", "𠀀", "𝒜", "Ⅻ", "²", "｜", "▁", "<think>", "</think>"]
    texts += ["".join(rng.choice(alphabet) for _ in range(rng.randrange(1, 180))) for _ in range(160)]
    vectors = [{"text": text, "ids": tokenizer.encode(text, add_special_tokens=False).ids} for text in texts]
    (reference_dir / "deepseek_api_reference.json").write_text(
        json.dumps({"source_sha256": SHA256, "vectors": vectors}, ensure_ascii=True, indent=1) + "\n", "utf-8",
    )
    print(f"Bundled {target.stat().st_size} bytes; generated {len(vectors)} reference vectors")


if __name__ == "__main__":
    main()
