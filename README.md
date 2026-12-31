# 单词 +1 · 联迪 M20 版

拍一件身边的东西，抠图、认词，再用 M20 的内置打印机打一张可以对折自测的中英单词卡。识别全部在本机完成，应用没有联网权限。

> **出处：** 本项目是 [Elise616/word-plus-one](https://github.com/Elise616/word-plus-one)（单词 +1，SUNMI V2s 版 0.3.0）的修改版，由原作者以 Apache-2.0 许可开源。创意、界面、词库、识别流程和卡片排版都来自原项目，感谢原作者。

An unofficial LANDI M20 port of [Elise616/word-plus-one](https://github.com/Elise616/word-plus-one), an offline flashcard maker originally written for the SUNMI V2s.

本版的改动：

- 打印从商米打印库改为联迪 OmniDriver，并增加打印机状态提示和测试。
- 使用独立的应用标识 `studio.shici.m20`，可与原版共存。
- 文档按 M20 重写。原版教程请看原项目。

<img src="docs/images/KITCHEN-003.png" width="243" alt="马克杯单词卡样张">

## 直接安装

在 [Releases](https://github.com/willcai456/word-plus-one-m20/releases) 下载 APK，用 `adb install -r` 或在允许安装本地应用的 M20 上打开。更新时直接覆盖安装，卸载会清空单词本。

## 从源码构建


- JDK 17、Android SDK Platform 34、Python 3.9+。
- **OmniDriver AAR**：联迪的专有 SDK，本仓库不提供。请向联迪或你的设备供应商获取 `xsuite-omnidriver-api` 0.10.1，放进 `app/libs/`，该目录只留一个 AAR。设备上的 OmniDriver 服务需不低于 1.4.0，可在应用的设备状态页查看。
- **识别模型**：运行 `python3 tools/fetch_models.py`，约 205 MB，脚本会校验 SHA-256。

### 编译

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

`./gradlew modelCheck` 会在电脑上用示例照片跑一遍全部模型。

## 在 M20 上打印

1. 装入 58 mm 热敏卷纸，卷径不超过 40 mm。
2. 确认系统设置里的打印模式不是标签模式。
3. 点「样卡 → 查看设备和打印机状态」，就绪后再打印。

M20SE 没有内置打印机，只能做卡和预览。

## 打印实现

代码在 `app/src/main/java/studio/shici/Printer.java`。

| 步骤 | OmniDriver 调用 |
|---|---|
| 连接 | `OmniDriver.me(context).init(OmniConnection)`，等 `onConnected()` |
| 检查 | `openDevice(0)`、`getStatus()`、`getValidWidth()` |
| 打印 | `setGray(3)`、`addImage(png, Align.LEFT, 0)`、`feedLine(3)`、`startPrint(OnPrintListener)` |
| 结束 | `closeDevice()`，页面关闭时 `destroy()` |

图片宽 384 点，高度补白到 8 的倍数，这是 `addImage` 的要求。

第三方组件见 [NOTICES.md](NOTICES.md)。许可为 [Apache-2.0](LICENSE)，署名见 [NOTICE](NOTICE)。本项目独立开发，与商米、联迪及 Apple 无隶属关系。
