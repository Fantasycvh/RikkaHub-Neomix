# External Language Pack Examples

[中文](README.md) | English

This directory provides small, ready-to-package Japanese examples demonstrating the file layout, Android format placeholders, Web UI interpolation, and same-ID incremental patch updates. Only a handful of strings are translated: missing Android entries fall back to the built-in language selected on the app's Language page, and missing Web entries follow the Web UI's own fallback rules.

These examples live under `docs/samples/` alongside the rule plugin and JS plugin samples. They are intended for language pack authors and are not compiled into the APK. When creating a full translation, export the current English template from **Settings → Preferences → Language → Export English template (.zip)** first, then use these examples as a reference.

## Directory & ZIP Layout

```text
docs/samples/language-packs/
├── README.md                         # Chinese guide (do not include in the ZIP)
├── README.en.md                      # This guide (do not include in the ZIP)
├── ja-JP-example/                    # Base pack: format 1, 11 Android entries
│   ├── manifest.json
│   ├── android/
│   │   ├── app.json
│   │   ├── search.json
│   │   └── oauth.json
│   └── web/
│       ├── common.json
│       ├── input.json
│       ├── markdown.json
│       ├── message.json
│       └── page.json
└── ja-JP-example-patch/              # Incremental patch: format 2, reuses base pack ID
    ├── manifest.json
    ├── android/
    │   └── app.json
    └── web/
        └── common.json
```

**`manifest.json`, `android/`, and `web/` must sit directly at the ZIP root — do not wrap them in an extra `ja-JP-example/` folder.** Include only JSON files at the paths listed above; do not include this README, screenshots, or other files. All JSON files must be UTF-8 encoded with no comments.

`manifest.json` is required. A full pack must also include at least one Android or Web translation file. Untranslated modules, namespaces, or keys can be omitted.

| Path | Contents |
| --- | --- |
| [`ja-JP-example/manifest.json`](ja-JP-example/manifest.json) | Pack ID, language tag, display name, version, and English source hashes |
| `android/app.json` | Main app strings; keys match `app/src/main/res/values/strings.xml` |
| `android/search.json` | Search module strings; keys match `search/src/main/res/values/strings.xml` |
| `android/oauth.json` | OAuth module strings; keys match `oauth/src/main/res/values/strings.xml` |
| `web/{common,input,markdown,message,page}.json` | The five namespaces under `web-ui/app/locales/en-US/`, preserving nested object structure |

Android JSON files are flat `"resource_name": "translation"` maps without `R.string.` or module prefixes. Web JSON files keep their original nested object hierarchy and must stay split by namespace.

## Manifest & Translation Guidelines

| Field | Specification |
| --- | --- |
| `formatVersion` | `1` for a full pack; `2` for an incremental patch (must also set `"isPatch": true`) |
| `product` | Fixed value: `rikkahub-neomix` |
| `id` | Stable pack identifier, 2–64 characters, lowercase letters, digits, `.`, `_`, `-` only, starting with a letter or digit; keep the same ID across updates |
| `locale` | Valid BCP-47 language tag, e.g. `ja-JP`, `ru-RU`, `es-419` |
| `nativeName` | Name displayed to users in the language list; must not be empty |
| `versionCode` / `versionName` | Integer `>= 1` (increment on updates) and display version string |
| `baselineHash` / `sourceHashes` | Take from the current English template exported by the app; `sourceHashes` uses `module/key` as keys and stores hashes of the **English source text**, not the translation |

These examples preserve the source hashes from when they were authored. If an English source string changes in a future release, the corresponding entry can be flagged as outdated. Do not edit hashes just to silence warnings — review the updated English text and update the translation first. Older installed packs that lack recorded hashes are conservatively flagged for review.

- Keep matching argument types for Android placeholders such as `%1$s` and `%2$d` in [`android/app.json`](ja-JP-example/android/app.json). Reordering by grammar (e.g. `%2$d … %1$s`) is allowed, but never change `%d` to `%s`.
- Keep Web interpolation variable names such as `{{label}}`, `{{enabled}}`, and `{{seconds}}` unchanged; they use i18next syntax, which is separate from Android format specifiers.
- Omit untranslated keys. Empty Android strings are ignored, and entries with invalid placeholders are skipped rather than overriding built-in resources.
- Low coverage in this example is expected — it is a minimal readable sample, not a full Japanese translation.

## Packaging & Trying It Out

From the repository root:

**Windows (PowerShell):**

```powershell
New-Item -ItemType Directory -Force .\build | Out-Null
Compress-Archive -Path .\docs\samples\language-packs\ja-JP-example\* -DestinationPath .\build\ja-JP-example.zip -Force
Compress-Archive -Path .\docs\samples\language-packs\ja-JP-example-patch\* -DestinationPath .\build\ja-JP-example-patch.zip -Force
```

**macOS / Linux:**

```bash
mkdir -p build
(cd docs/samples/language-packs/ja-JP-example && zip -r ../../../../build/ja-JP-example.zip manifest.json android web)
(cd docs/samples/language-packs/ja-JP-example-patch && zip -r ../../../../build/ja-JP-example-patch.zip manifest.json android web)
```

1. Copy both ZIP files to your phone's **Downloads** folder.
2. Open **Settings → Preferences → Language → Import language pack (.zip / .xml)**, pick `ja-JP-example.zip`, review the preview, and enable it.
3. The Language page title changes to `言語`, and the import button reads `言語パックを読み込む`. Open the Web client and select `日本語（サンプル）` to see the Web UI translations.
4. Import `ja-JP-example-patch.zip`: the import button updates to `言語パックをインポート`, a translation is added for the export template button, and the Web UI's `新しいチャット` updates to `新しい会話` (reload the Web page to verify). All other Android entries and Web namespaces from the base pack are preserved.
5. Select **Built-in (follow system / app language)** to exit the sample; deleting the sample pack does not affect built-in resources.

Incremental patches require an already-installed base pack with the same `id`: Android strings are merged per key, and Web JSON objects are merged recursively. Full packs replace the installed pack entirely — old translations and Web files omitted from a same-ID full pack are not retained. Older app builds reject format 2 patches; any unmarked format 1 patch exported by an earlier version should be re-exported so it is not installed as a full pack.

Standalone Android `strings.xml` import is also supported: select an XML file, fill in the language tag, display name, and optional author, and the app generates a local pack. Standalone XML import does not include Web UI resources.
