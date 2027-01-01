# Vivid Paintings

Minecraft 模组：上传自己的图片并挂在墙上。

## 玩法

- 合成：`画 + 纸`（无序），或在创造模式的“功能方块”里拿取。
- 放到墙、地板或天花板上，右键打开画廊。
- 上传：把文件拖进窗口、点“选择文件”，或粘贴路径 / 网址。支持 PNG、JPEG、WebP；BMP 和 GIF（只取第一帧）会转成无损 PNG。
- 画廊里左键使用图片，右键查看大图、隐藏或删除。
- “外观”里可以调整：
  - 大小（最大 16 格）和位置（每次 1/16 格，可以沿着墙一直移动）。放大后碰到旁边的画时会自动避让
  - 对齐方式：保持图片比例，或者用拉伸、填充、裁剪占满整数格
  - 旋转和翻转，只影响这幅画，不修改图片文件
  - 画框和背景：可以用任意方块，包括其他模组的
  - 发光、贴纸模式、贴纸背面可见，以及贴近看时像素是锐利还是平滑
- 画挂在离它中心最近的实心方块上，这个方块被破坏时画会掉落。移动画时会自动更换。
- 潜行右键会穿过画，作用于后面的方块。例如空手潜行右键，可以打开藏在画后面的箱子。

服务器和客户端都要安装。

1.16.5 需要 Forge 36.2.20 以上（更早的版本有 Log4j 安全漏洞），用 Java 8 运行即可。

## 画质

- 上传的文件原样保存和传输，不重新编码，只删除定位、拍摄设备等隐私信息。
- 近看时显示原始像素；远看时使用按 2 倍逐级缩小的版本，避免闪烁。
- 默认不裁剪、不拉伸，画会自动贴合图片比例。

## 性能

图片被切成 256×256 的小块，只有屏幕上看得见、并且当前距离需要的小块才会进入显存。
所以显存占用取决于屏幕分辨率，而不是图片的大小和数量。
解码在后台线程完成，每帧只上传少量小块。

## 配置

`config/vividpaintings.json`，修改后重启游戏生效。

| 选项 | 默认值 | 说明 |
| --- | --- | --- |
| `server.maxImageSide` | 8192 | 图片最大边长（像素） |
| `server.maxMegapixels` | 50 | 图片总像素上限（宽 × 高，单位百万） |
| `server.maxFileMegabytes` | 64 | 单个文件上限，像素少的图片上限更低 |
| `server.maxImagesPerPlayer` | 1000 | 每位玩家的图片数量上限 |
| `server.maxMegabytesPerPlayer` | 1024 | 每位玩家的图片总容量上限 |
| `server.maxMegabytesTotal` | 10240 | 整个服务器的图片总容量上限 |
| `server.uploadPermissionLevel` | 0 | 上传所需的权限等级，0 表示所有人 |
| `server.moderatorPermissionLevel` | 2 | 管理他人图片所需的权限等级 |
| `server.megabytesPerSecondPerPlayer` | 4 | 每位玩家的下载限速 |
| `server.megabytesPerSecondTotal` | 20 | 服务器总下载限速 |
| `server.maxAvoidBlocks` | 2 | 调整尺寸时，画最多移动几格来避让旁边的画（0～8） |
| `client.videoMemoryMegabytes` | 512 | 显存上限，按需占用，不足时自动降低清晰度 |
| `client.diskCacheMegabytes` | 4096 | 本地磁盘缓存上限 |
| `client.tileUploadsPerFrame` | 4 | 每帧最多上传多少小块 |
| `client.smoothCloseUp` | false | 贴近看时是否平滑像素，每幅画可以在“外观”里单独设置 |

图片保存在 `<存档>/vividpaintings/`，没有任何记录引用的文件会自动删除。客户端缓存在 `<游戏目录>/vividpaintings_cache/`，按服务器分开存放，可以随时删除。

## 开发

Gradle 需要用 JDK 21 运行，另外需要安装 JDK 8，用来检查旧版本的兼容性（Gradle 会自动找到）。

```
gradlew build                                   # 包含单元测试，jar 在各版本的 build/libs
gradlew :core:check                             # 只编译和测试与游戏无关的代码，Java 21 和 Java 8 各一遍
gradlew :fabric:runGametest                     # 在专用服务器上检查，NeoForge 是 :neoforge:runGameTestServer
gradlew :fabric:runSelftest                     # 自动进游戏检查，NeoForge 同理
```

1.16.5 和 1.7.10 已冻结，等 1.21.1 的功能全部完成后再更新，在那之前可能编译不过，原因见 [ROADMAP.md](ROADMAP.md)。默认构建不包含它们，需要时加上 `-PoldVersions`：

```
gradlew :forge-1.16.5:build -PoldVersions
gradlew :forge-1.16.5:runSelftest -PoldVersions
gradlew :forge-1.7.10:runObfClient -PoldVersions -Pselftest   # 用打包好的 jar 在真正的 1.7.10 里检查
```

设置环境变量 `SELFTEST_ONLY=look` 后，1.21.1 的 `runSelftest` 只检查外观、样式界面和实体查找性能，大约一分半钟；设置为 `move` 时只检查移动画，`search` 只测实体查找性能。

`runSelftest` 从 `fabric/runs/selftest/images` 读取测试图片，截图写到 `<加载器>/runs/selftest/output`。

| 目录 | 内容 |
| --- | --- |
| `core` | 所有版本共用的代码和资源，不使用任何 Minecraft 的类，可以单独编译和测试 |
| `common` | 1.21.1 的代码，Fabric 和 NeoForge 共用 |
| `fabric`、`neoforge` | 1.21.1 两个加载器各自的部分 |
| `forge-1.16.5` | 1.16.5 的代码，已冻结 |
| `forge-1.7.10` | 1.7.10 的原型，已完成对 `core` 设计的验证，不发布，已冻结 |
