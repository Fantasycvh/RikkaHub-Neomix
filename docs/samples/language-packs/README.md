# 外置语言包示例

中文 | [English](README.en.md)

这里提供可打包导入的日语小样，演示文件结构、Android 格式占位符、Web 插值及同 ID 增量更新。它只翻译少量词条，未提供的 Android 词条按应用语言页选择的内置语言回退，Web 词条按 Web 自身的回退规则显示。

示例放在 `docs/samples/`，与规则插件、JS 插件示例并列；它面向语言包作者，不参与 APK 资源编译。制作完整翻译时，建议先在应用的「设置 → 偏好设置 → 语言」导出当前版本的英文模板，再参考这里编辑。

## 目录与 ZIP 结构

```text
docs/samples/language-packs/
├── README.md                         # 本说明，不放入语言包 ZIP
├── README.en.md                      # 英文说明，不放入语言包 ZIP
├── ja-JP-example/                    # 基础包：格式 1，11 条 Android 译文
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
└── ja-JP-example-patch/              # 增量补丁：格式 2，沿用基础包 ID
    ├── manifest.json
    ├── android/
    │   └── app.json
    └── web/
        └── common.json
```

**ZIP 根目录必须直接是 `manifest.json`、`android/`、`web/`，不能多套一层 `ja-JP-example/`。** 包内只放上述约定路径的 JSON 文件；不要加入本 README、截图或其他文件。所有 JSON 使用 UTF-8，不写注释。

`manifest.json` 必须存在；完整包还须至少包含一个 Android 或 Web 翻译文件。未涉及的模块、命名空间或词条可省略。

| 路径 | 内容 |
| --- | --- |
| [`ja-JP-example/manifest.json`](ja-JP-example/manifest.json) | 包 ID、语言标签、显示名、版本及英文源文 hash |
| `android/app.json` | 主应用资源，键与 `app/src/main/res/values/strings.xml` 对应 |
| `android/search.json` | 搜索模块资源，键与 `search/src/main/res/values/strings.xml` 对应 |
| `android/oauth.json` | OAuth 模块资源，键与 `oauth/src/main/res/values/strings.xml` 对应 |
| `web/{common,input,markdown,message,page}.json` | 对应 `web-ui/app/locales/en-US/` 的五个命名空间，保留嵌套层级 |

Android JSON 是「资源名 → 字符串」的平面对象，键不带 `R.string.` 或模块前缀。Web JSON 保留原来的对象结构，不能把所有命名空间混在同一个文件中。

## 清单与译文编辑

| 字段 | 写法 |
| --- | --- |
| `formatVersion` | 完整包为 `1`；增量补丁为 `2` 且必须有 `isPatch: true` |
| `product` | 固定为 `rikkahub-neomix` |
| `id` | 稳定的包身份，2–64 字符，仅小写字母、数字、`.`、`_`、`-`，首字符为字母或数字；更新时保留原 ID |
| `locale` | 合法语言标签，例如 `ja-JP`、`ru-RU`、`es-419` |
| `nativeName` | 用户在语言列表中看到的名称，不能为空 |
| `versionCode` / `versionName` | 前者是至少为 1 的整数，更新时递增；后者是展示用版本号 |
| `baselineHash` / `sourceHashes` | 以应用导出的当前英文模板为准；`sourceHashes` 的键是 `模块/资源名`，值是英文源文 hash，不是译文 hash |

此示例保留编写时的源 hash。应用英文源文后续变化时，相关词条可被标为过期；不要为清除提示而改写 hash，应先核对新源文、更新译文。旧安装包缺少 hash 时会保守提示复核。

- Android 示例 [`android/app.json`](ja-JP-example/android/app.json) 中的 `%1$s`、`%2$d` 必须保留对应参数类型；允许按语序调整位置，例如 `%2$d … %1$s`。不要把 `%d` 改成 `%s`。
- Web 的 `{{label}}`、`{{enabled}}`、`{{seconds}}` 等变量名保持不变；它们与 Android 的格式占位符不是同一种语法。
- 缺少译文时直接省略该键。Android 空字符串会被忽略；无效占位符不会覆盖内置资源。
- 示例覆盖率低是正常现象；它是可读的小样，不是完整日语翻译包。

## 打包与体验

从仓库根目录执行 PowerShell：

```powershell
New-Item -ItemType Directory -Force .\build | Out-Null
Compress-Archive -Path .\docs\samples\language-packs\ja-JP-example\* -DestinationPath .\build\ja-JP-example.zip -Force
Compress-Archive -Path .\docs\samples\language-packs\ja-JP-example-patch\* -DestinationPath .\build\ja-JP-example-patch.zip -Force
```

1. 将两个 ZIP 放到手机「下载」目录。
2. 在「设置 → 偏好设置 → 语言 → 导入语言包」选择 `ja-JP-example.zip`，预览后启用。
3. 语言页标题变为「言語」，导入按钮显示「言語パックを読み込む」；打开 Web 客户端并选择「日本語（サンプル）」可体验 Web 译文。
4. 再导入 `ja-JP-example-patch.zip`：导入按钮变为「言語パックをインポート」，新增导出按钮译文；Web 的「新しいチャット」变为「新しい会話」（刷新 Web 页面后查看）。基础包其他 Android 译文及 Web 命名空间保留。
5. 选择内置语言即可退出示例；删除示例包不会影响内置语言资源。

补丁必须先有同 ID 原包，Android 按词条合并，Web 对象递归合并。完整包是整体替换：同 ID 完整包中未包含的旧译文及 Web 文件不会保留。旧客户端会拒收格式 2 补丁；此前导出的无标记格式 1 补丁应重新导出，避免被当成完整包安装。

也支持单独导入 Android `strings.xml`：选择 XML 后填写语言标签、显示名等信息，由应用生成本地包；此方式不包含 Web 资源。
