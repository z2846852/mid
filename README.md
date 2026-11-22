# 音阶光域 / NoteLight · Android V0.1

**麦克风声音 → 音符估计 → 88 键舞台式动态视觉**。独立、离线、无广告、无网络权限，专门面向横屏投影。

## 功能

- 真正的 `AudioRecord` 麦克风采集（22,050 Hz / PCM16 / 单声道），在后台采集线程做音高分析。
- **SOLO**：YIN 单基频估计，适合清唱或单音演奏，提供音名和 Hz。窗口 2,048 点；测试音 261.63、440、659.26 Hz 正确识别。
- **CHORD\***：4096 点 Hann + FFT + 谐波显著度筛选，最多输出约 5 个候选音；这是实验性多音估计，不是专业钢琴转录模型。
- 横屏沉浸画面：88 键轮廓（52 白键 + 36 黑键）、青蓝到紫色光轨、柔和粒子、延迟衰减、不同音高空间定位。
- 三种视觉模式：`TRAIL`（光迹）、`NEBULA`（光雾）、`LINK`（音间连线）。
- `MIC LIVE / DEMO` 切换；底部键盘可以直接触摸触发视觉效果，便于没有钢琴时调试。
- Android 8.0+；建议横屏全屏、稳定支架或无线投屏。

## 使用

1. 打开 APP，允许麦克风权限；右上角 `MIC LIVE` 表示正在采集。
2. 唱一个音或弹单音，观察它触发的琴键和光迹。
3. 点击 `SOLO/CHORD*` 切换单音 / 实验性多音模式。
4. 点击 `TRAIL/NEBULA/LINK` 切换视觉模式。
5. 点击 `MIC LIVE/DEMO` 切换免麦克风演示模式，或直接点击底部键盘试听视觉响应（不发声）。

## GitHub Actions 自动构建 APK

本仓库：[z2846852/mid](https://github.com/z2846852/mid)。

1. 在仓库的 **Actions → Build Android APK** 查看 `main` 分支自动构建；也可点击 **Run workflow** 手动运行。
2. 构建成功后进入对应 Workflow Run → **Artifacts → NoteLight-debug-apk**，下载 ZIP 并解压获得 `app-debug.apk`。
3. 将 APK 复制至 Android 手机安装，首次运行需授权麦克风权限。

工作流使用 JDK 17、Gradle 8.9、Android SDK 35、Android Gradle Plugin 8.7.3。构建需能访问 Maven/Google 依赖源。没有附带 Gradle wrapper；CI 通过 `gradle/actions/setup-gradle` 提供受控的 Gradle 版本。

本地构建：安装 JDK 17、SDK 35 和 Gradle 8.9，运行 `gradle :app:assembleDebug`。

## 目前已知的真实限制

- **不能保证和弦对应所有实际按键**：频谱谐波可能误触发琴键；相邻半音簇可能被抑制。动态效果可以容错，但 MIDI 式精确转录不行。
- V0.1 的 FFT 只对约 55 Hz 以上提供较有意义的候选（键盘显示仍为 88 键）；超低钢琴音 A0-A1 待下一阶段做多分辨率/模型支持。
- 实时性由 Android 录音驱动、分析窗口和渲染延迟共同决定；**未在实体设备上测得端到端延迟或帧率**。
- 当前视觉使用 Android 原生硬件加速 Canvas（无 OpenGL / Vulkan shader）；适合第一版效果验证，无法承诺舞台级 GPU 粒子规模。
- 初版没有音符录制、外置 USB MIDI、视频录屏、投影连接设置，也没有导入神经网络模型。

## 技术路线和开源参考

本项目源代码自行实现（不复制以下项目的代码）；可在后续替换算法后端。

- [PitchVis](https://github.com/heinzelotto/pitchvis)：MIT，Android 离线、多音音高可视化、VQT、Rust / Bevy。值得借鉴频域检测和色彩映射。
- [PitchTrace](https://github.com/ahooop/pitchtrace)：MIT，Kotlin YIN 音高检测、实时钢琴卷帘。值得参考识别准确度和 UI 测试实践。
- [PitchPlease](https://github.com/markusstrasser/pitchplease)：Web 多音检测和钢琴模型。值得对照是否需要换成神经网络。
- [Piano Transcription Inference](https://github.com/qiuqiangkong/piano_transcription_inference)：专用钢琴 88 键转录研究，适合高精度离线功能。

## 后续建议

最先做真机实验：稳定弹奏 C4 / E4 / G4、C 大三和弦、五度、加延音踏板和远近不同距离的演奏，测量漏检、误检和从起音到画面反应的时延。验证后再决定要不要引入 TensorFlow Lite / ONNX 多音模型、GPU shader 与外接 MIDI。
