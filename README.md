# 音阶光域 NoteLight（安卓）

> **统一开发与 CI/CD 约定：** 所有活跃工程均采用 `main` 作为唯一日常开发分支。ChatGPT、Codex 及其他开发者直接在 `main` 修改、提交和推送，无需创建功能分支或 PR、无需额外合并环节，以便快速触发已配置的 CI/CD（持续集成与持续交付）。具体触发范围以各仓库现有工作流为准；保留必要的构建、签名、完整性验证及独立自动化测试。除非仓库所有者明确要求，否则不得改变此开发方式。

一款把麦克风拾取的音高实时转换为 **88 键钢琴与抽象舞台视觉** 的离线 Android 应用。适合手机横屏、电视、投影仪和墙面投射。

> 当前版本 0.5.1。麦克风使用真实音频输入，支持 A0—C8 的 88 键声学识别。多音结果为保守的音高估计，不等同于 MIDI；密集和弦、踏板混响、手机麦克风的低频衰减仍会影响准确率。

## 📦 下载最新版 APK

**[⬇ 直接下载 NoteLight.apk（最新版）](https://github.com/z2846852/mid/releases/latest/download/NoteLight.apk)**

**[查看所有历史发布版本](https://github.com/z2846852/mid/releases)** · [构建记录（仅供排查）](https://github.com/z2846852/mid/actions/workflows/android.yml?query=branch%3Amain)

`main` 分支构建并通过测试后，会自动将**单个可安装的 APK** 发布到 GitHub Releases。点击上面的固定链接就能下载，不必进入 Actions，也不必解压 ZIP。私有仓库需先登录有权限的 GitHub 账号。

如果旧版 APP 内升级出现 HTTP 415，先通过上述链接手动覆盖安装一次新版；已保存的 PAT 不需要重建。Android 系统仍会要求确认安装。

## 已实现的 14 种视觉风格

| 风格 | 视觉语言 | 音乐响应 |
| --- | --- | --- |
| 琴键光丝 | 钢琴位置向上延伸的光轨 | 音高决定位置，起音触发尾迹 |
| 迷雾星云 | 光雾、柔和粒子 | 音高决定位置与色彩 |
| 和弦星座 | 多音节点连线 | 活跃和弦决定连线结构 |
| 极光帷幕 | 青蓝紫色的流动光幕 | 音高局部抬升帷幕 |
| 水纹共振 | 在空间扩散的同心椭圆 | 每个起音触发对应位置波纹 |
| 万花镜像 | 旋转的多重几何对称 | 音高改变图案半径及能量 |
| 行星轨道 | 分层轨迹、环绕光点 | 不同音高归属不同轨道 |
| 音符烟花 | 起音绽放的粒子光束 | 音高决定爆发位置，力度决定规模 |
| 霓虹之城 | 透视网格和发光高楼 | 88 键的能量驱动建筑高度 |
| 层叠山峦 | 相互交错的轮廓地形 | 音高与持续能量塑造地貌 |
| 流星光雨 | 不同音高的流星下落 | 每个起音生成一条移动光迹 |

所有视觉效果均由本仓库原生 Canvas 代码实现，没有复制或嵌入第三方预设。

## 使用方法

1. 启动应用，授予麦克风权限，默认实时分析声音。
2. 点击右上角「选风格」，从 14 种效果中任意切换。
3. 点击「麦克风」可切换为「演示」。演示状态下会**自动播放可视化音符序列**，无须对着麦克风发声。
4. 风格面板底部可切换「演示乐句：琶音 / 和弦 / 旋律」。
5. 可在风格面板开启「投影模式」，隐藏钢琴和文字，只保留全屏视觉及右上角的「选风格」入口。
6. 点击「单音 / 钢琴多音」切换最强音跟踪与最多 6 个音的和弦检测。正常模式下也可直接点击底部琴键，手动触发光效。

## 技术结构

- Android 8.0+，Java 17，核心音频分析离线运行；应用内 GitHub 更新功能需要网络权限。
- `AudioInput.java`：`AudioRecord` 采集 22,050Hz PCM，优先未处理音频输入，后台线程计算。
- `PitchAnalyzer.java`：8192 点长窗解析低音与 2048 点短窗捕捉高音；频谱局部噪声抑制、谐波模板匹配、迭代去重、跨帧平滑。
- `VisualizerView.java`：统一中文界面、音符事件、琴键映射、原有三种视觉效果与画廊。
- `StageEffects.java`：新增八种原创 Canvas 实时视觉效果。
- `tests/PitchAnalyzerTest.java`：纯 Java 人工合成音频测试。

## APK 自动构建

下载入口已置顶。所有提交到 `main` 的更改都会通过 [GitHub Actions](https://github.com/z2846852/mid/actions/workflows/android.yml) 自动构建：

- 构建名称：`Build Android APK`
- **首选下载：** [NoteLight.apk](https://github.com/z2846852/mid/releases/latest/download/NoteLight.apk)，自动发布到 GitHub Releases，直接安装。
- **备用构建产物：** `NoteLight-debug-apk`（Actions ZIP，主要用于调试）。
- 每次成功的主分支构建对应独立 Release，可从[历史发布](https://github.com/z2846852/mid/releases)找回旧 APK。

## 灵感与进一步扩展

视觉研究参考 [projectM](https://github.com/projectM-visualizer/projectm)、[Butterchurn](https://github.com/jberg/butterchurn) 以及 [Android OpenGL ES 音频可视化示例](https://github.com/nekocode/MusicVisualization)。这些项目不作为本应用的直接运行依赖；今后如要支持复杂预设和实时 GLSL 效果，可以独立增加 OpenGL ES 渲染后端。

**限制**：当前特效主要反映音高、音符起音及激活强度，不涉及真实打击力度 MIDI 速度或钢琴踏板检测。正式舞台演出还需要针对不同 Android GPU、投影传输延迟和音频输入设备进行压力测试。

## 应用内检查更新（V0.3）

点顶栏「更新」→「设置 / 更换访问令牌」→「检查更新」，发现新版本后下载并调用 Android 系统安装器。

仓库 `z2846852/mid` 是**私有仓库**：GitHub 不允许不带鉴权下载 Actions 构建产物。应当在 GitHub 创建仅授权此仓库的 fine-grained PAT，权限只需 **Actions: Read-only**，切勿使用拥有写入权限的通用 PAT。令牌使用 Android Keystore AES-GCM 在本机加密保存，不会上传至开发者服务器；更新检查和下载直接请求 GitHub HTTPS。令牌可能过期，届时可更换。

更新数据直接来自每次 `main` 分支最新成功的 `Build Android APK` 构建，无需先制作 Release；下载的是**完整 APK**，可以直接跳过中间版本。GitHub Artifacts 有保留期限，更新会选择最新未过期的成功构建。

**签名迁移：** V0.1/V0.2 构建使用 GitHub 临时 debug keystore，新版无法通过 Android 签名校验直接覆盖安装；初次迁移 V0.3 需要先卸载旧版再安装 V0.3。从 V0.3 开始使用仓库内仅供个人开发的固定测试签名，可以覆盖安装新版本。此固定测试密钥不适合公开商用发布；正式发布需改为 CI Secrets 管理的独立签名密钥。

只有用户明确点击「下载并安装」才触发 APK 下载；实际安装仍需用户在系统界面确认。本功能未实现无人值守静默安装。


## 0.4.0：GPU 光场与更新诊断

- 默认显示「丝绸光场」，另有「谐振光环」「液态霓虹」：使用 OpenGL ES 2.0 绘制光幕、波环和空间雕塑，音符音高与强度参与画面生成；旧版 11 种 Canvas 风格仍可在画廊选择。
- 进入「更新」→「设置 / 更换访问令牌」，首次会调用 GitHub Actions API 做权限验证，成功后才将令牌加密保存在本机。
- 只需将 Fine-grained PAT 授权给 `z2846852/mid` 私有仓库，并设置 **Repository permissions → Actions → Read-only**。如果有多个仓库，确保明确选择了 mid。
- 401 通常是无效/过期令牌；403 是权限不足或请求限流；404 可能是未授权仓库或构建不存在。以应用显示的具体步骤为准，不要把 PAT 粘贴进聊天。
- 如果希望 **完全无 PAT 更新**，需要另设可公开读取的 APK 发布位置，并明确允许 APK 对外公开；在当前私有仓库下无法无凭据下载 Actions Artifact。
- 第一次安装 V0.4 可以直接从 GitHub Actions 的成功构建中下载 APK；之后使用应用内检查更新。


## 0.5.0：钢琴识别核心重构

- 音域覆盖 A0（27.5 Hz）到 C8（4186 Hz），不再把低于 55 Hz 的琴键直接排除。
- 低音使用 8192 点长窗，通过基频及多个谐波确认音高；高音额外使用最新 2048 点短窗，改善快速旋律的响应。
- 用局部频谱背景抑制和谐波解释后的频谱扣除，减少一个低音引起多个高八度误亮灯；跨帧平滑减少闪烁。
- 尝试 UNPROCESSED 麦克风，失败后回退 VOICE_RECOGNITION 与 MIC（不同设备仍可能有硬件降噪）。
- CI 增加钢琴范围、相邻半音、和弦、弱基频低音和短高音的合成信号测试。
- 注意：不使用曲谱先验去“猜”《梦中的婚礼》，也不宣称能精确分离任意录音中的所有同时按下的琴键。若真机仍有误判，请提供包含原始音频的十几秒录音，以便针对真实设备和琴声回归。


## 0.5.1：修复自动更新下载 HTTP 415

- 修复 Actions Artifact ZIP 下载请求使用错误 `Accept: application/octet-stream` 导致 GitHub REST 接口返回 HTTP 415。
- GitHub API 请求始终使用 `Accept: application/vnd.github+json`，重定向到签名下载地址时使用 `Accept: */*`。
- GitHub 访问令牌只发送到首个 `api.github.com` 请求，绝不带到下载 CDN。
- README 开头提供稳定的 APK 下载入口，可用来手动安装此修复版；后续更新再使用应用内功能。

## 统一检查并更新
按照 [MyKit 更新规范](https://github.com/z2846852/mykit/blob/b275855f62c232a0017f39272248f9a338afa4e0/docs/update-ux.md)，进入更新窗口即检查、自动下载、校验并启动 Android 安装器，显示真实下载大小、百分比和速度，不重复确认。NoteLight 当前仍使用原 Actions ZIP 全量更新，显示的是实际 ZIP 下载字节，并非差分 APK；固定签名、Release 版本策略及差分生产迁移仍待专项验证，不能把本次 UI 修改当成已接入差分。仅缺失或失效 PAT 时需要配置。

## MyKit 差分更新迁移
保留原包名、固定开发签名及 build-N 版本。新 Release 包含 NoteLight.apk、NoteLight-updates.json 和可用的 BTDPAT01 差分，使用 MyKit 6b4d60d5 的差分生成、还原与签名检查脚本。新 PAT 推荐 Contents Read；旧仅 Actions Read 凭据可退回原 ZIP 完整包路径。更新统一自动检查、匹配差分、显示实际下载字节与速度、校验 SHA256/包名/版本/证书、调用系统安装。此 Java 兼容实现尚不是完整 MyKit Gradle 依赖；首次远端构建及手机覆盖安装需要验证。

公共组件依赖遵循 [MyKit 快照同步规范](https://github.com/z2846852/mykit/blob/main/docs/snapshot-sync.md)；在 My Dev 的 Kit 页面查看状态，宿主独立编译，未登记或定制代码需审核，不覆盖签名、业务数据与宿主接线。
