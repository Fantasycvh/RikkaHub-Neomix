The default local estimator uses `deepseek_api.tokenizer.json.gz`, an unchanged,
gzip-compressed `tokenizer.json` from the DeepSeek API documentation's offline pack:

- Documentation: https://api-docs.deepseek.com/zh-cn/quick_start/token_usage/
- Download: https://cdn.deepseek.com/api-docs/deepseek_v4_tokenizer.zip
- Retrieved: 2026-11-29
- Uncompressed SHA-256: `89085f12ef79460ac5f66d1119325ddfc694b4ab209d80bbd81d35f081dc9614`
- Vocabulary including added tokens: 129280

`scripts/prepare_deepseek_tokenizer.py` reproduces this resource and the independent
reference vectors with Hugging Face `tokenizers==0.23.1`. The Kotlin loader checks
the source hash. Updating the data requires reviewing the adapter and regenerating
the vectors together.

The adapter applies the three sequential isolated splits, byte-level mapping,
explicit BPE merge priorities, and added-token matching. It inserts no BOS/EOS or
chat template. Stable and volatile ranges share complete pre-token boundaries;
their counts must equal full tokenization. Disk caches include a data and adapter
fingerprint, so counts from another tokenizer cannot be reused.

These are local text estimates. Provider chat formatting, tool wrappers, images,
and other models' tokenizers can produce different billed usage. The provider's
returned usage remains authoritative.

`cl100k_base.bin.gz` remains available for explicit compatibility tests; it is no
longer the registry default. Unavailable tokenizers retain the heuristic fallback.
