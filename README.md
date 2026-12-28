# 表情联想 EmoteHint

一个 Android 小工具：在 QQ、B 站、Discord 等任意 App 里打字时，从**你自己收藏的表情包**里实时推荐合适的那张。

为 VTuber 圈而做：打「草」「てぇてぇ」「seethe」，都能从你的表情库里找到对应的梗图，中英日黑话互通。

> 打「我破防了」→ 弹出哭、呜呜、泪目的表情；打「伊那哭了」→ 优先推荐这个角色哭的表情；打错同音字、拼错英文也能找到。

本项目**不包含、也不提供任何表情素材**。表情库需要你自己准备。

## 写在前面

我非常喜欢 HLGG 上海量的 memes，也喜欢大家一起发 memes 的氛围。但平时在其他地方想用这些表情实在很困难，不管是找图还是联想，都有不少阻碍，于是就想自己造一个工具来用用。

不过本人对代码和开发一窍不通，只会 vibe coding，整个开发过程都是我"许愿"、Claude Opus 5.5 动手完成的。我觉得现在的样子还很粗糙，也比较乱，但我水平有限，只能先做到这里了。

另外，因为我是中文母语者，所以目前 App 界面和说明文档都只有中文版（README 末尾有一段简短的英文介绍）。如果有人愿意帮忙翻译成其他语言，非常欢迎！

希望 GitHub 上能有感兴趣的朋友，给些建议，或者一起把它改进得更好。欢迎提 Issue 和 Pull Request！

—— mashiro

---

## 功能

- **打字实时联想**：在微信、QQ、Discord、B站等任意 App 的输入框打字，停顿一下就弹出推荐栏
- **中文优化**：关键词、同义词、网络用语、拼音同音（「苦死了」也能想到「哭」）、英文拼写容错
- **角色识别**：提到角色名时，优先推荐这个角色的表情
- **越用越准**：记住你打了什么词之后选了哪张表情
- **收藏 / 最近使用**：点开空输入框时显示
- **「更多」面板**：按 全部 / 收藏 / 最近 / 角色 筛选，上下翻
- **长按预览**：GIF 会动起来播放
- **一键发送**：复制后粘贴，或直接分享给当前 App
- **在手机上管理**：从任意 App「分享 → 添加到表情联想」收集新图；改关键词、删除
- **电脑端 AI 批量打标签（可选）**：用本地多模态模型（Ollama + Qwen3-VL）逐张看图生成中文描述，几千张一晚上跑完
- **隐私**：所有匹配都在手机本地完成，不联网、不上传；不读取密码框

## 隐私说明

本 App 使用 Android **无障碍服务**读取当前输入框里的文字，用来匹配表情。

- 文字只在手机本地用于匹配，**不会保存聊天内容，也不会发送到任何地方**（App 没有申请网络权限）
- 密码框里的内容不会被读取
- 「参考对方最后一句话」功能默认关闭；开启后会读取输入框上方的一段文字，同样只在本地使用
- 学习记录（你打的关键词和选择的表情）只保存在本机，可以在设置里一键清除

---

## 安装

1. 在 [Releases](../../releases) 下载最新的 `.apk` 并安装
2. 打开 App，按页面上的步骤操作：
   - **导入表情数据包**（制作方法见下文）
   - **开启无障碍服务**：设置 → 无障碍 → 表情联想。如果提示「受限设置」无法开启：设置 → 应用 → 表情联想 → 右上角 ⋮ → 允许受限制的设置，再回去开启
   - **防止被杀后台**（国产系统）：在「应用启动管理」里允许自启动、后台活动
3. 在任意输入框打字试试

## 制作表情数据包（电脑端，Windows）

需要 [Python 3](https://www.python.org/downloads/)。脚本都在 `tools/` 文件夹里。

1. 把你的表情图片（png / gif / jpg / webp / avif）放进一个文件夹，子文件夹随意
2. 打开 `tools/config.py`，把 `EMOTE_DIR` 改成这个文件夹，`OUT_DIR` 改成数据包的输出位置
3. 依次双击：
   - `1_看图生成描述.bat`（可选：用本地模型看图写关键词，需要先安装 [Ollama](https://ollama.com) 并 `ollama pull qwen3-vl:4b-instruct`）
   - `生成梗词库.bat`（把词库对照表合并成同义词，几秒钟）
   - `2_生成索引.bat`
   - `3_生成手机数据包.bat`
4. 把生成的 `emote_pack.zip` 拷到手机，在 App 里点「选择表情数据包（.zip）导入」

也可以直接双击 `一键生成并推送.bat`，会依次完成以上步骤，并用 adb 推送到手机。

---

## 自己扩充图库

### 在手机上（最简单，不用电脑）

- **加图**：在相册、QQ、微信里看到想要的图 → 分享 → **添加到表情联想**，填上角色和关键词。也可以在 App 里点「添加自己的图片 / GIF」一次选多张
- **改关键词**：在推荐栏或「试一试」里长按表情 → 改关键词
- **删图**：长按表情 → 🗑 删除（点两次确认）。数据包里的图只是隐藏，可以在 App 里一键恢复

手机上加的图和改动，重新导入数据包也不会丢。想同步回电脑：App 里点「导出在手机上改过的关键词」，把 `手动修正_手机.csv` 放进 `EMOTE_DIR`。

### 在电脑上（批量）

**1. 放图片**

- 直接丢进 `EMOTE_DIR` 的任意子文件夹，靠文件名和看图模型自动识别
- 想自己指定角色和关键词：放在 `EMOTE_DIR\自定义\角色名\关键词1 关键词2.gif`，文件夹名就是角色，文件名就是关键词（空格分开）。角色名和已有角色文件夹同名时会归到一起

**2. 让英文文件名能被认出来（可选）**

- **角色**：`tools/build_emote_index.py` 开头的 `CHARACTERS`，写「文件夹名：英文代号」。自带的是 hololive 等 VTuber 的示例，换成你自己的
- **动作**：`tools/动作词表.csv`，写「英文后缀,中文关键词」，比如 `cry,哭`、`spin,转圈`。`inacry.png` 会被识别成「伊那 + 哭」

**3. 改某张图的关键词**

编辑 `EMOTE_DIR\手动修正.csv`（第一次生成索引时自动创建）：原名、角色、中文关键词。这里写的优先级最高。

**4. 重新生成**：看图（只有新图才需要）→ `2_生成索引.bat` → `3_生成手机数据包.bat` → 手机上重新导入

---

## 自己扩充词库

词库决定「你打的字」能联想到哪些表情。核心是 [《用法分类表》](tools/用法分类表.md)：中文梗、英文梗、日文都挂到同一个「用法」上（比如 `mock_tilt` 对方破防时嘲讽 = 你急了 / 红温 / seethe），用法一致就能互相联想。

### 1. 加自己的口头禅、圈子黑话（推荐）

编辑下面两个表（Excel 打开，**另存为时选「CSV UTF-8」**）：

- `tools/V圈黑话对照.csv`：圈子里通用的黑话
- `tools/我的常用语.csv`：你自己的口头禅（这个文件不会上传到 GitHub，没有就新建一个，表头和 `V圈黑话对照.csv` 一样）

每行一条：

| 梗 | 别名（空格分隔，可含日文/英文） | 释义 | 圈子 | 用法 | 英文对应（/ 分隔） | 语气强度 | 冒犯程度 | 来源 |
|---|---|---|---|---|---|---|---|---|
| 牛福 | 牛福。。 | 离谱、震惊，带吐槽 | 自己 | shock sarcasm | | 1 | 0 | 自己 |

「用法」填 1～2 个 id，从《用法分类表》里选；语气强度 1～3，冒犯程度 0～2。

不知道自己有哪些口头禅？在 App 设置里打开「记录我发出去的话」（只存在本机），用一两周后点「导出我的常用语」，按次数从高到低就是了。

### 2. 简单的同义词

`tools/同义词.txt`：一行一组，同一行的词互相联想，空格分隔。适合补充「哭 呜呜 泪目」这种不需要分用法的词。

### 3. 公开梗库 + 本地模型（可选）

`生成梗词库_用模型.bat` 会把公开的中文网络梗下载到你自己电脑上，用本地模型按《用法分类表》归类。小模型容易归错，结果在 `tools/梗词库/人工检查.csv`，改好的行另存为 `人工修正.csv`，再双击 `生成梗词库.bat`。

- 数据来源：[NooBlock/astrbot-rag-kb](https://github.com/NooBlock/astrbot-rag-kb)（Buzzword 流行语、V吧黑话）、[EzraX21/meme-archive](https://github.com/EzraX21/meme-archive)、[zhufuhai666-hub/cn-mcp](https://github.com/zhufuhai666-hub/cn-mcp)、[debugtheworldbot/lol-meme-wiki](https://github.com/debugtheworldbot/lol-meme-wiki)、[gaowanliang/NMSL](https://github.com/gaowanliang/NMSL)
- 这些语料大多没有声明开放许可，**本仓库不包含也不分发它们**；脚本只把数据下载到你本地供个人使用，请遵守各上游仓库的说明

### 4. 重新生成：`生成梗词库.bat` → `3_生成手机数据包.bat` → 手机上重新导入

（只改了词库的话不用重新生成索引。）

---

## 改了什么，要运行哪几步

| 改了什么 | 依次运行 |
|---|---|
| 加了新图 | `1_看图生成描述.bat`（可选）→ `2_生成索引.bat` → `3_生成手机数据包.bat` |
| 改了角色表、动作词表、手动修正 | `2_生成索引.bat` → `3_生成手机数据包.bat` |
| 改了对照表、我的常用语 | `生成梗词库.bat` → `3_生成手机数据包.bat` |
| 改了同义词.txt | `3_生成手机数据包.bat` |
| 不确定 | `一键生成并推送.bat`（全部跑一遍） |

每次都要把新的数据包导入手机。App 里的收藏、学习记录、手机上加的图和改动都会保留。

## 从源码编译

1. 用 [Android Studio](https://developer.android.com/studio) 打开本仓库根目录
2. 首次同步如果提示 Gradle JVM 不兼容，选 **Use JVM 21**
3. 手机开启 USB 调试，点运行 ▶

发布签名版：**Build → Generate Signed App Bundle / APK → APK**。签名密钥（`.jks`）请妥善备份，**不要提交到仓库**。

无第三方依赖，只使用 Android 系统 API。最低支持 Android 10。

```
app/src/main/java/.../
├── MatchEngine.kt   联想引擎（关键词 / 同义词 / 拼音 / 拼写容错 / 角色）
├── EmoteService.kt  无障碍服务 + 悬浮推荐栏
├── Store.kt         设置、收藏、学习记录
├── PackStore.kt     数据包导入与加载
├── UserEmotes.kt    手机上自己添加的表情
├── AddActivity.kt   分享添加
├── EditActivity.kt  改关键词 / 删除
├── Preview.kt       GIF 预览
└── ...
tools/               电脑端：看图打标签、生成索引、打包
```

---

## 免责声明

- 本项目只是一个工具，**不包含、不提供、不分发任何表情图片**
- 用户自行导入的图片，其版权归原作者所有；请只在个人范围内使用，遵守相关作者和版权方的规定
- 角色名称等仅作为示例数据，相关权利归各自的权利人所有

## 许可证

[GPL-3.0](LICENSE)。你可以自由使用、修改和分发；分发修改后的版本时，也必须以 GPL-3.0 开源。

---

## English

**EmoteHint** suggests stickers/emotes from **your own library** as you type in any Android app.
Chinese-optimized matching (keywords, synonyms, pinyin homophones, typo tolerance), per-character boosting, learns from your picks, favorites/recents, GIF preview, and an optional PC pipeline that auto-tags thousands of images with a local vision model (Ollama + Qwen3-VL).
Everything runs on-device; no network permission. No emote assets are included. Licensed under GPL-3.0.

Note: the app UI and docs are currently Chinese-only, since the author is a native Chinese speaker. Translations are very welcome — feel free to open an Issue or a Pull Request.
