# 内容热更新方案规划

> 状态：**1.1 已实现。** 本文是选型依据，落地后的实际形态见下方「落地结果」。
> 关联：`SubjectToolbox-dash/docs/CONTENT_UPDATES.md`（后台仓库的原设计稿）。本文对其中若干结论做了修正，差异见 §11。
> 日期：2026-11-22

## 落地结果（1.1）

按 §6 的分层方案实现，P0–P2 全部完成，P3 只做了后台发布页、没做签名：

| 计划项 | 实际 |
| --- | --- |
| manifest v2（真实 bytes + sha256） | 已实现，`tools/content/gen_manifest.py` 生成，32 个文件 / 111.33 MB |
| `AssetReader` 覆盖层读取 | 已实现，6 个 JSON 调用点零改动；缓存改进程级 24 条 LRU |
| 逐文件增量下载 + SHA-256 校验 | 已实现，`core:data/content/ContentRepositoryImpl` |
| 回滚 | 改为「复制旧版成新版本号」，原因见下 |
| 远程示意图 | 已实现，清单带 `diagrams`，客户端并进生物 / 地理列表 |
| 词库不进自动通道 | 已实现，客户端直接跳过 `kind=sqlite` |
| 签名 | **未实现**，当前只有 HTTPS + SHA-256 |

两处与原计划的偏差值得记下来：

1. **回滚不能只改指针**。客户端判断条件是「云端版本 > 本地版本」，把生效版本指回旧号客户端不会动。
   最终把「回滚到此版」实现成「复制目标版本的文件与示意图，生成一个新版本号」，既立刻生效又保持版本号单调递增。
2. **发布必须继承上一版的示意图**。只改一条诗词时，如果发布请求里 `diagrams` 为空就把之前推的图冲掉了；
   现在服务端按「上一版全量 + 本次新增 - 本次移除（`removeDiagramIds`）」合并。
3. **WebView 不能直接加载 `file://` 私有目录**。真机联调时云端示意图能进列表、点开却是一片空白：
   WebView 的渲染进程是沙箱化的，读不到 `filesDir` 下的 `file://`（`android_asset` 例外，由 WebView 自己处理）。
   最终改成**虚拟 https 源**：所有内容统一走 `https://content.stb.local/<path>`，
   由 `WebViewClient.shouldInterceptRequest` 在应用进程里读覆盖层 / assets 再喂给 WebView。
   代价是要自己给 MIME（woff2 必须给对），好处是页面里的相对路径与 `file://` 时代完全一致。

---

## 1. 一句话结论

**manifest.json 现在只是一个「关于页的版本号」，系统没有把它当清单用。**
因此可以自由重构它的格式和语义，风险接近于零；同样因为没人依赖它，云端更新必须连带改造读取层（`AssetReader`），否则下载下来的文件永远没人读。

推荐路线：**按内容体积分三层，各用各的通道**——JSON 走覆盖层（秒级生效、~1 MB）、HTML 走整目录覆盖层（~2 MB）、SQLite 词库不进日常通道（110 MB，跟 APK 走）。不做整包 ZIP、不做差分包、不做断点续传。

---

## 2. manifest.json 现在到底在干什么

### 2.1 唯一消费者

`core/data/.../AssetReader.kt` 里只有三个函数真正读它：

```kotlin
fun AssetReader.manifest(): ContentManifest   // 解析 JSON
```

再往上只有一处 UI：

```kotlin
// feature/settings/.../SettingsScreen.kt:193
InfoRow("内容版本", manifest?.contentVersion?.toString() ?: "未读取到")
```

**全工程再无第二处读取。** 没有任何代码用 `datasets[].path` 决定去读哪个文件。

### 2.2 各功能其实都是硬编码路径

| 功能 | 位置 | 路径写法 |
| --- | --- | --- |
| 古诗文 | `PoetryRepository` | 常量 `"content/chinese/poems.json"` |
| 英语语法 | `GrammarRepository` | 常量 `PATH` |
| 公式库 | `FormulaRepository` | 常量 `PATH` |
| 方程式 | `ChemistryRepository` | 常量 |
| 元素周期表 | `ElementRepository` | 常量 |
| 汉语词库 | `ChineseDictionaryRepository` | `context.assets.open("content/chinese/zhdict.db")` |
| 英汉词库 | `DictionaryRepository` | `context.assets.open("content/english/dict.db")` |
| 细胞分裂 / 地球自转 / KaTeX 页 | 三个 Screen | `file:///android_asset/content/...` |

也就是说 `datasets[].path` 字段是**冗余声明**——它和代码里的常量重复，且天然会漂移。

### 2.3 现存字段的实际质量

| 字段 | 现状 | 问题 |
| --- | --- | --- |
| `contentVersion` | `6`（Int） | 原设计稿写的是 `"2026.12.01"` 字符串，**类型冲突**。谁也没改，因为没人读 |
| `builtAt` | `2026-11-15T18:00:00+08:00` | 手工填的，不是构建生成 |
| `datasets[].bytes` | **4 个是 0**，其余 3 个也不准 | `zhdict` 写 15183872（14.5 MB），实际 24 MB；`dict.db` 写 12902400（12.3 MB），实际 87 MB。**拿它做磁盘预算会直接算错** |
| `datasets[].version` | 1/3/2/2/1/1/1 | 与 APK 版本无关联，改内容时没人保证递增 |

词库真正的版本控制根本不在 manifest，而在两个常量 + stamp 文件：

```kotlin
// ChineseDictionaryRepository
const val ASSET_VERSION = "2"     // → databases/zhdict.db.version
// DictionaryRepository
const val ASSET_VERSION = "4"     // → databases/dict.db.version
```

首启复制逻辑已经是**正确且可复用**的：临时文件写入 → 校验 stamp → rename 覆盖 → 保留生词本。这是全工程最成熟的一段内容版本管理代码，值得直接沿用（见 §7.2）。

### 2.4 结论

manifest 现在是「名不副实的清单」：声明自己是路由表，实际是展示文本。这带来两个后果：

1. **好消息**：重构格式不会破坏任何逻辑，老客户端读新 manifest 也不会崩（`AssetReader.manifest()` 全部用 `optInt/optString`，只有 `id`/`path` 是硬取，保持字段名即可）。
2. **坏消息**：「云端更新」不是加一个下载器就完事，必须同时把读取层改成可切换的，否则文件下下来没人读。

---

## 3. 先量体积：98 / 1 定律

实测 `app/src/main/assets/content/`：

| 层 | 内容 | 体积 | 占比 | 更新频率 |
| --- | --- | --- | --- | --- |
| JSON | poems 139 KB + grammar 565 KB + formulas 170 KB + equations 100 KB + elements 27 KB | **≈ 1.0 MB** | 0.9% | 高（改错别字、补条目） |
| HTML/静态 | formula（含 KaTeX 字体/JS/CSS）+ biology + geography | **≈ 2 MB** | 1.8% | 低 |
| SQLite | zhdict.db 24 MB + dict.db 87 MB | **≈ 110 MB** | **98%** | 极低（词库换代） |

这张表决定了整个方案：**98% 的体积是几年才换一次的词库，1% 的体积是每周都想改的 JSON。**

原设计稿为「1 MB 的 JSON」设计了 200 MB 预算、断点续传、差分包、对象存储——优化的对象错了。真正需要频繁更新的是那 1 MB。

---

## 4. 四个方案

### 方案 A｜整包 ZIP 全量替换（原设计稿路线）

```
/v1/content/manifest → 下载 pack.zip → 校验 sha256 + 签名
→ 解压 staging/<ver>/ → 原子切换 current 指针 → 保留 previous
```

- **优点**：一致性最强（要么全旧要么全新）；回滚只需切指针；实现路径清晰。
- **缺点**：改一条诗词要重下 1 MB（可接受）或 110 MB（不可接受，所以词库必须分包）；需要 ZIP 解压 + 路径穿越防护；磁盘上同时存在 staging/current/previous 三份。
- **改动量**：中偏大。解压、签名、原子切换、回滚状态机都要新写。
- **适合**：首装分发、大版本切换、词库换代。

### 方案 B｜逐文件增量拉取（manifest 驱动）

```
/v1/content/manifest → 逐文件比对 sha256 → 只下载变化的文件
→ 写入 files/content/.staging/ → 全部成功 → 逐个 rename 进 files/content/
```

- **优点**：流量最小（改一个文件只下那一个）；不需要 ZIP、不需要解压，**没有路径穿越攻击面**；服务端实现极简（一个静态文件接口）。
- **缺点**：多文件时是多次请求（但这里最多 7 个文件，且带连接复用）；原子性要靠「先 staging 后批量 rename」自己保证；文件删除需要用 tombstone 或在清单里显式列出。
- **改动量**：小。一个下载器 + 一个 hash 校验 + 一次 rename 循环。
- **适合**：本项目的 JSON 层，几乎是为它量身定做的。

### 方案 C｜覆盖层 overlay（asset 兜底 + files 优先）

```
读取时：files/content/<path> 存在 → 用它；否则 → 回落 assets/<path>
更新时：直接往 files/content/ 写（配合方案 B 的 staging）
回滚时：删掉 files/content/ 即恢复出厂内容
```

- **优点**：**磁盘与风险都最小**——只存变化过的文件，APK 内永远是兜底；回滚是「删目录」这种不可能失败的操作；单文件损坏不影响其它功能；不需要维护 current/previous 指针状态机。
- **缺点**：同一份内容有两个来源，排查时要先确认读的是哪一份；**文件删除无法表达**（assets 里还有，删了 overlay 就回落到旧文件）；HTML 的相对路径引用（KaTeX 的 `katex.min.js`/fonts）必须整目录一起覆盖，不能只替换 `index.html`。
- **改动量**：极小。改 `AssetReader` 内部一处 + 两个词库仓库各一处。
- **适合**：JSON 层、HTML 目录层。

### 方案 D｜纯远程只读（不落地 / 仅内存缓存）

```
每次打开功能 → GET /v1/content/{path} → 直接解析
```

- **优点**：改动最小，永远最新，零磁盘预算，天然没有「版本不一致」问题。
- **缺点**：**直接破坏产品核心卖点（离线优先）**；首次进入功能页有网络延迟；流量不可控；离线时功能直接不可用。
- **结论**：不能做主方案。但可以作为一个**很小的补充**——「内容纠错即时通道」：只对单条 JSON 记录（如某个公式写错）做远程覆盖，且必须有本地缓存兜底。不建议第一版就做。

### 方案 E｜订阅式分片（规模化演进方向）

按科目/教材版本拆包，学校只订阅自己用的那几本。当前 7 个数据集、1 MB JSON，完全没必要。**记录为演进方向，本期不做。**

---

## 5. 横向对比

| 维度 | A 整包 ZIP | B 逐文件增量 | C 覆盖层 | D 纯远程 |
| --- | --- | --- | --- | --- |
| 一次更新的流量 | 全量（1 MB / 110 MB） | 仅变化文件（KB 级） | 仅变化文件 | 每次打开都请求 |
| 磁盘占用 | 3 份（staging+current+previous） | 1 份 | 仅变化文件 | 0 |
| 回滚难度 | 切指针（需状态机） | 重下旧版 | **删目录** | 切换服务端版本（全局） |
| 一致性保证 | 强（原子） | 中（批量 rename） | 中（同 B） | 无 |
| 实现成本 | 高 | **低** | **低** | 极低 |
| 离线可用 | 是 | 是 | 是 | **否** |
| 失败爆炸半径 | 全局（整包坏=全部坏） | 单文件 | **单文件** | 全局 |
| 路径穿越风险 | 有（解压） | **无** | 无 | 无 |
| 适合层 | 首装 / 词库 | JSON | JSON / HTML | 纠错补丁 |

---

## 6. 推荐方案：分层混合（C 为骨架，B 为传输）

不选一个方案用到底，因为三类内容的特征完全不同。

```
┌─────────────────────────────────────────────────────────┐
│ L1  JSON 层  ≈1.0 MB   ← 高频更新，overlay + 逐文件下载   │
│     poems / grammar / formulas / equations / elements    │
├─────────────────────────────────────────────────────────┤
│ L2  静态页层 ≈2.0 MB   ← 低频，整目录 overlay + 统一入口  │
│     formula(含 KaTeX) / biology / geography              │
├─────────────────────────────────────────────────────────┤
│ L3  词库层   ≈110 MB   ← 极低频，不进日常通道             │
│     zhdict.db / dict.db → 跟 APK 版本走，或手动「下载」   │
└─────────────────────────────────────────────────────────┘
         ↑ 全部以 APK assets 为保底，files/content 为覆盖层
```

**为什么 L3 不进日常通道**：110 MB 的下载在学校平板上是事故级别的操作（流量、磁盘、断网中断）。词库换代应该跟 APK 版本走；确有需要时，在设置里放一个明确的「下载增强词库」开关，Wi-Fi + 充电 + 手动触发 + 明确显示体积。这也正好复用了现有 `ASSET_VERSION` + stamp 机制，不需要新代码。

**为什么 L1/L2 用 overlay 而不是 ZIP**：回滚 = 删目录，这是任何方案里最不可能失败的回滚。对一个面向学校的离线应用，「坏了能一键恢复」比「更新快 200ms」重要得多。

**L2 的关键约束**：`formula/` 目录里 `index.html` 通过相对路径引用 `katex.min.js`、`katex.min.css`、`fonts/*.woff2`。只替换 `index.html` 会导致「新页面 + 旧 KaTeX」的错配，所以**必须整目录原子覆盖**（先写 `formula.staging/`，再 rename 成 `formula/`）。

---

## 7. 落地设计

### 7.1 manifest v2

保持字段名不变（老客户端 `getString("id")`/`getString("path")` 是硬取，改名会崩），只加字段：

```jsonc
{
  "schema": 2,
  "contentVersion": 7,               // 单调递增 Int，与 v1 语义一致
  "versionName": "2026.12.01",       // 仅用于展示，不参与比较
  "minAppVersionCode": 4,            // 低于此 versionCode 不应用（防新字段被旧代码读崩）
  "builtAt": "2026-11-22T10:00:00+08:00",
  "datasets": [
    {
      "id": "english.grammar",
      "version": 3,
      "path": "content/english/grammar.json",
      "bytes": 578273,               // 必须真实，脚本生成
      "sha256": "9f2a…",             // 新增
      "kind": "json"                 // json | html-dir | sqlite，决定该走哪一层
    }
  ],
  "signature": "ecdsa-p256:…"        // 对「去掉 signature 后的规范化 JSON」签名
}
```

三点说明：

- **`contentVersion` 继续用 Int**，不要按设计稿改成日期字符串。字符串比较会遇到 `"2026.9.1" vs "2026.10.1"` 这类坑，而 Int 单调递增没有歧义；日期放 `versionName` 只做展示。
- **`bytes` 必须由脚本生成**。当前 4 个 0 + 3 个错值，是手写维护失败的证据。建议加 `tools/content/gen_manifest.py`，在 CI 或本地打包前重算 bytes/sha256/version。
- **`kind` 决定更新策略**：`json` → 逐文件；`html-dir` → 整目录；`sqlite` → 不进通道。

### 7.2 读取层改造（最关键，也最便宜）

**JSON 层：只改 `AssetReader` 内部，8 个调用点零改动。**

所有调用点都是 `AssetReader(context)`，构造签名不变，所以这是纯净的内部重构：

```kotlin
class AssetReader(context: Context) {
    private val app = context.applicationContext
    private val assets = app.assets
    private val overlay = File(app.filesDir, "content")   // 覆盖层根
    private val stamp = File(overlay, ".version")          // 当前生效内容版本

    fun rawText(path: String): String = cache.getOrPut(path) {
        val file = File(overlay, path.removePrefix("content/"))
        if (file.isFile) file.readText(Charsets.UTF_8)
        else assets.open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
}
```

顺带必须修的两个隐患：

1. **缓存没有上限也没有并发保护**。现在是 `mutableMapOf`，非线程安全，且永不释放。grammar 单文件 565 KB，现有内容全量驻留约 1 MB 尚可，但一旦可热更就必须设上限（建议 8 MB LRU）+ `ConcurrentHashMap`。
2. **缓存与版本切换的一致性**。切版本后必须让缓存失效。最简单的做法：`cache` key 前缀当前 `contentVersion`，或切换成功后清空整个 cache 并通知已打开的页面重建（本期可接受「下次进入功能页生效」）。

**HTML 层：统一 WebView 入口。**

现在三个 Screen 各自硬编码 `file:///android_asset/content/...`，无法热更。两个选择：

| 做法 | 成本 | 说明 |
| --- | --- | --- |
| `androidx.webkit.WebViewAssetLoader` | 加一个依赖（~100 KB） | 把 `/content/` 映射到「overlay 优先 / assets 兜底」，是官方推荐做法 |
| `WebViewClient.shouldInterceptRequest` 手写拦截 | 约 40 行，无依赖 | 用假 origin（如 `https://content.stb.local/`）拦截，自己决定读哪份；符合项目「不引第三方库」的取向 |

考虑到项目连 OkHttp 都不引（`CloudApi` 手写 `HttpURLConnection`），建议用手写拦截，保持依赖一致性。

**SQLite 层：复用现有机制，不重写。**

两个 Repository 的 `copyAsset()` 已经是「写 tmp → rename → 写 stamp」的正确形态，只需把来源从 `assets.open()` 换成「overlay 优先」：

```kotlin
val source = File(overlay, "chinese/zhdict.db").takeIf { it.isFile }?.inputStream()
    ?: context.assets.open("content/chinese/zhdict.db")
```

并把 stamp 内容从常量 `ASSET_VERSION` 改成 manifest 里对应 dataset 的 `version`，这样词库版本也能被 manifest 统一描述（而不是散落在两个 Kotlin 文件里的魔法字符串 `"2"` / `"4"`）。

注意：**替换词库前必须先关闭已打开的 SQLiteDatabase**，否则 rename 在部分机型上会失败或导致 WAL 残留。现有代码在首启时天然没有打开的连接，但热更场景下未必——需要在替换前显式 `close()`，且要处理「正在查词时被替换」的并发。

### 7.3 更新流程

```
前台启动 / 每次 /v1/config 修订号变化 / 手动检查
        │
        ├ 离线 → 直接跳过，不发请求
        │
        ├ GET /v1/config 已有 content{version, available, bucket}  ← 服务端已实现，客户端在丢
        │   （available=false 即灰度未命中，结束）
        │
        ├ 云端 version ≤ 本地 version → 结束
        │
        ├ GET /v1/content/manifest → 校验签名 + minAppVersionCode
        │
        ├ 逐 dataset 比对 sha256，筛出变化集合
        │   ├ kind=json   → 逐文件下载到 .staging/
        │   ├ kind=html-dir → 整目录下载到 <name>.staging/
        │   └ kind=sqlite → 跳过（除非用户手动触发）
        │
        ├ 逐个校验 sha256 → 全部通过才批量 rename 进 files/content/
        │
        ├ 写 .version = contentVersion → 清 AssetReader 缓存
        │
        └ 上报 content_applied 事件（版本、文件数、耗时、失败原因）
```

**复用现有基础设施**，不要另起一套：

- `NetworkState.isOnline()` 已有；
- `CloudApi` 已有 GET/POST + 重定向 + 超时，单文件下载只需加一个「流式写到文件」的重载；
- `CloudControlImpl` 的退避（`backoffMillis`）与 mutex 串行化可直接复用；
- 遥测队列已有，`content_applied` 只是新增一个事件名。

### 7.4 服务端新增

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/v1/content/manifest` | 返回 manifest v2；支持 `If-None-Match` |
| GET | `/v1/content/file?path=` | 单文件，支持 `ETag`/`Range`；只允许清单内路径 |
| 管理端 | `/api/content/publish` | 上传文件 → 服务端算 sha256、生成 manifest、递增版本 |

灰度**不用新写**：`server/config-domain.ts:484` 已经有

```ts
const contentAvailable = config.content.rollout >= 100 || bucket <= config.content.rollout
```

按 `SHA-1(SN)` 分桶，结果稳定，且已经随 `/v1/config` 下发到客户端——只是 `CloudControlImpl.parseSnapshot()` 目前完全没解析 `content` 字段，把它丢了。**这意味着灰度的服务端部分已经做完了，客户端补十来行解析就能用。**

### 7.5 签名

原设计稿写 Ed25519。**这里有个实际风险**：Android 默认 Provider 对 Ed25519 的支持要到 API 33，而项目 `minSdk = 26`，在 26–32 上 `Signature.getInstance("Ed25519")` 很可能直接抛 `NoSuchAlgorithmException`。要么引入 BouncyCastle/Tink（与项目「不引第三方库」的取向冲突），要么换成 **ECDSA P-256 / `SHA256withECDSA`**——`java.security` 从 API 1 就有，零依赖，密钥与签名体积也完全够用。

建议：**ECDSA P-256，公钥硬编码在 `BuildConfig` 或 `res/raw`**。

不过签名在 P1 可以先不做——因为内容只从自家 HTTPS 域名下载，且逐文件 sha256 已能防传输损坏。签名防的是「服务端被攻破后下发恶意 HTML」，属于加固项，放 P3。**但 sha256 必须 P1 就有**，它同时承担完整性校验和「哪些文件变了」的判定，是增量的基础。

---

## 8. 分阶段落地

| 阶段 | 范围 | 工作量 | 验收标准 |
| --- | --- | --- | --- |
| **P0 打地基** | manifest v2 + 生成脚本（真实 bytes/sha256）+ `AssetReader` overlay 读取 + 缓存加锁与上限 | 0.5 人日 | 手动往 `files/content/` 放一个改过的 `grammar.json`，进语法页能看到改动；删掉即恢复 |
| **P1 能更新** | 解析 `/v1/config` 的 content 字段 + `/v1/content/manifest` + 逐文件下载校验 + staging→rename + `.version` stamp + 设置页「检查更新」 | 1.5 人日 | 云端发 v7，设备在 Wi-Fi 下自动更新，杀进程重进后内容仍是新的；断网时功能不受影响 |
| **P2 补全形态** | WebView 统一入口（formula 整目录）+ 词库 stamp 接 manifest + 缓存失效 | 1 人日 | 公式页 KaTeX 从 overlay 加载正常；词库版本可被 manifest 描述 |
| **P3 可控性** | 后台内容发布页（上传→生成清单→发布→回滚）+ 遥测事件 + 签名校验 | 1 人日 | 后台能发一版、看成功率、一键回滚 |
| **P4 按需** | 断点续传 / 差分包 / 词库手动下载 | 视需要 | —— |

**P0 + P1 两天就能覆盖「改一条诗词、补一条公式」这类真实需求**，这也是 90% 的更新场景。

---

## 9. 风险与对策

| 风险 | 影响 | 对策 |
| --- | --- | --- |
| JSON 结构变更把老客户端读崩 | 崩溃 | `minAppVersionCode` 门禁 + 只做「加字段」不做「改字段」；`AssetReader.manifest()` 已全用 `optXxx`，保持字段名即可 |
| 半更新状态（下了 3 个文件，第 4 个失败） | 内容错配 | 全部落 `.staging/`，全量校验通过后才批量 rename；失败保留旧 overlay |
| 缓存不失效，用户看不到新内容 | 更新「无效」 | `contentVersion` 进 cache key，或切换后清空 cache |
| 替换词库时 DB 正在被读 | rename 失败 / 数据损坏 | 替换前关闭所有连接；失败则保留旧库，下次启动重试 |
| WebView 只换 index.html 不换 KaTeX | 页面白屏或公式错乱 | `kind=html-dir` 强制整目录原子替换 |
| 手写 manifest 字段失真 | 进度条/磁盘预算算错 | 生成脚本统一产出，不允许手改 |
| 磁盘写满 | 平板变砖 | L1+L2 上限 8 MB，写入前检查可用空间；L3 不进通道 |

---

## 10. 与既有系统的衔接

- **不破坏离线**：overlay 为空 = 完全等价于现在的行为。这是这套方案最重要的性质。
- **不动 `CloudControl` 的主循环**：内容检查挂在 `/v1/config` 修订号变化之后，复用已有 mutex 与退避，不新起轮询。
- **不动遥测队列**：只新增事件名。
- **不动版本提示**：APK 更新仍走应用市场提示，内容更新静默进行，只在设置里显示「内容版本 / 云端可用版本 / 检查更新」。
- **不引入第三方库**：下载用现有 `CloudApi` 扩展，WebView 用手写拦截，签名用 JDK 自带 ECDSA。

---

## 11. 对原设计稿（`CONTENT_UPDATES.md`）的修正

| 原稿结论 | 本文建议 | 理由 |
| --- | --- | --- |
| 全量 ZIP 包 + 原子切换 current 指针 | JSON/HTML 改 overlay，ZIP 只在首装/大包时可选 | 1 MB 内容 + 2 MB 静态页不值得维护三份目录和指针状态机；overlay 回滚=删目录 |
| `contentVersion` 用 `"2026.12.01"` | 保持 Int 单调递增 + 加 `versionName` | 字符串比较有坑；且现网 manifest 就是 Int，改动会引发类型冲突 |
| 签名用 Ed25519 | ECDSA P-256 / `SHA256withECDSA` | minSdk 26，Ed25519 到 API 33 才进默认 Provider，需实测确认 |
| 200 MB 包体上限、断点续传、差分包 | 本期不做 | 真正高频更新的内容只有 1 MB，重下全量也就几秒；差分包留给词库场景 |
| 词库与 JSON 走同一套包机制 | 词库旁路，跟 APK 版本走 + 手动下载入口 | 110 MB 是 98% 的体积，混进日常通道会让每次检查都变成流量事故 |
| 新增 `/v1/content/download/:version` | 增加 `/v1/content/file?path=`（逐文件） | 单文件接口服务端实现更简单，且天然没有 ZIP 解压与路径穿越问题 |

---

## 12. 明确不做

- 不做 APK 自更新（学校市场统一安装）；
- 不做任何代码/插件下发（dex、so、AndroidManifest 一律不动）；
- 不做远端删除用户本地内容（只能覆盖，不能删 assets 里的兜底文件）；
- 不做内容更新的强制弹窗（静默 + 设置页可见即可）；
- 不做后台推送通道（复用现有前台轮询，符合「无后台常驻」的设计约束）。
