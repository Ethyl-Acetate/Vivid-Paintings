# Vivid Paintings

Minecraft 模组：上传自己的图片并挂在墙上。

## 玩法

- 合成：`画 + 纸`（无序），或在创造模式的“功能方块”里拿取。
- 放到墙、地板或天花板上，右键打开画廊。
- 上传：把文件拖进窗口、点“选择文件”，或粘贴路径 / 网址。支持 PNG、JPEG、WebP；BMP 和 GIF（只取第一帧）会转成无损 PNG。
- 画廊里左键使用图片，右键查看大图、隐藏或删除。
- “尺寸与画框”里可以调整大小（最大 16 格）、画框、发光和贴纸模式。

服务器和客户端都要安装。

1.16.5 需要 Forge 36.2 以上，用 Java 8 运行即可。

## 画质

- 上传的文件原样保存和传输，不重新编码，只删除定位、拍摄设备等隐私信息。
- 近看时显示原始像素；远看时使用按 2 倍逐级缩小的版本，避免闪烁。
- 图片不裁剪、不拉伸，画会自动贴合图片比例。

## 性能

图片被切成 256×256 的小块，只有屏幕上看得见、并且当前距离需要的小块才会进入显存。
所以显存占用取决于屏幕分辨率，而不是图片的大小和数量。
解码在后台线程完成，每帧只上传少量小块。

## 配置

`config/vividpaintings.json`，修改后重启游戏生效。

| 选项 | 默认值 | 说明 |
| --- | --- | --- |
| `server.maxImageSide` | 8192 | 图片最大边长（像素） |
| `server.maxFileMegabytes` | 64 | 单个文件上限 |
| `server.maxImagesPerPlayer` | 1000 | 每位玩家的图片数量上限 |
| `server.uploadPermissionLevel` | 0 | 上传所需的权限等级，0 表示所有人 |
| `server.moderatorPermissionLevel` | 2 | 管理他人图片所需的权限等级 |
| `server.megabytesPerSecondPerPlayer` | 4 | 每位玩家的下载限速 |
| `server.megabytesPerSecondTotal` | 20 | 服务器总下载限速 |
| `client.videoMemoryMegabytes` | 512 | 显存上限，按需占用，不足时自动降低清晰度 |
| `client.diskCacheMegabytes` | 4096 | 本地磁盘缓存上限 |
| `client.tileUploadsPerFrame` | 4 | 每帧最多上传多少小块 |
| `client.smoothCloseUp` | false | 贴近看时是否平滑像素 |

图片保存在 `<存档>/vividpaintings/`，客户端缓存在 `<游戏目录>/vividpaintings_cache/`（可以随时删除）。

## 开发

Gradle 需要用 JDK 21 运行，1.16.5 另外需要安装 JDK 8（Gradle 会自动找到）。

```
gradlew build                    # jar 在 fabric、neoforge 和 forge-1.16.5 的 build/libs
gradlew :fabric:test             # 单元测试
gradlew :fabric:runSelftest      # 自动进游戏检查，:neoforge 和 :forge-1.16.5 同理
```

`runSelftest` 从 `fabric/runs/selftest/images` 读取测试图片，截图写到 `<加载器>/runs/selftest/output`。

| 目录 | 内容 |
| --- | --- |
| `core` | 在所有版本里写法相同的代码和资源 |
| `common` | 1.21.1 的代码，Fabric 和 NeoForge 共用 |
| `fabric`、`neoforge` | 1.21.1 两个加载器各自的部分 |
| `forge-1.16.5` | 1.16.5 的代码 |
