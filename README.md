# 音阶光域 NoteLight（安卓）

> **统一开发与 CI/CD 约定：** 所有活跃工程均采用 `main` 作为唯一日常开发分支。ChatGPT、Codex 及其他开发者直接在 `main` 修改、提交和推送，无需创建功能分支或 PR、无需额外合并环节，以便快速触发已配置的 CI/CD（持续集成与持续交付）。具体触发范围以各仓库现有工作流为准；保留必要的构建、签名、完整性验证及独立自动化测试。除非仓库所有者明确要求，否则不得改变此开发方式。

用麦克风把人声或钢琴变成可以投到墙上的实时画面。识别、演示和渲染都在本机完成。

**[下载最新 APK](https://github.com/z2846852/mid/releases/latest/download/NoteLight.apk)** · [历史版本](https://github.com/z2846852/mid/releases) · [构建记录](https://github.com/z2846852/mid/actions/workflows/android.yml)

## 0.6.0

- **人声 / 钢琴**：人声跟踪一个连续音高，钢琴分辨同时响起的音符。输入模式与画面可独立切换。
- **年轮**：每次起音触发在空间扩散的光环；同时按下的音仍有各自的亮点。
- **瀑布**：音符沿 88 键位置进入画面，长按和松开形成不同长度的光轨。
- **投影**：全屏弱化控件。实时模式安静时没有假音符；想预览效果可切换到独立演示。
- **更新**：保留既有包名、签名和应用内更新路径。差分、全量包和签名校验继续由原工作流处理；也可从 Releases 下载正式 APK 覆盖安装。

## 测试与限制

- `tests/PitchAnalyzerTest.java` 覆盖合成音高、和弦、低音和噪声；`tests/ProjectionTimelineTest.java` 覆盖音符时间轴和 88 键位置。
- 人声基频估计参考 [YIN](https://pubmed.ncbi.nlm.nih.gov/12002874/)；钢琴以谐波信号迭代估计多个音高，参考[多基频估计与谐波扣除](https://zenodo.org/records/1416740)。没有内置第三方音频样本或视觉预设。
- 麦克风识别不是 MIDI。手机的低频衰减、强混响和密集和弦仍会影响准确率；正式演出前建议用实际设备和彩排音源验收。

公共组件依赖遵循 [MyKit 快照同步规范](https://github.com/z2846852/mykit/blob/main/docs/snapshot-sync.md)。
