# Vivid Paintings

Minecraft 模组：上传自己的图片并挂在墙上。

## 玩法

- 合成：`画 + 纸`（无序），或在创造模式的“功能方块”里拿取。
- 放到墙、地板或天花板上。右键空白的画打开画廊，右键已有图片的画打开“外观”，在那里点“画廊”可以换图片。挂画的人是所有者，只有所有者和管理员可以修改这幅画，其他人只能看和破坏。
- 上传：把文件拖进窗口、点“选择文件”、按 Ctrl+V 粘贴剪贴板里的图片，或粘贴路径 / 网址。支持 PNG、JPEG、WebP；BMP 和 GIF（只取第一帧）会转成无损 PNG。
  - 可以一次选择多张，依次上传，并显示每张的进度和失败原因。关闭界面后会在后台继续
  - 可以缩小尺寸或降低画质，并显示压缩后的文件大小。默认按原图上传
- 画廊里左键使用图片，右键查看大图、编辑信息、隐藏或删除，点右上角的星星收藏。换成其他图片时使用它的默认尺寸，选择画上已有的图片时尺寸不变。详见[画廊](#画廊)。
- 按 `I` 屏蔽或举报正在看的画，可以在“控制”里改键。详见[屏蔽图片](#屏蔽图片)和[举报图片](#举报图片)。
- “外观”里可以调整：
  - 大小（最大 16 格）和位置（每次 1/16 格，可以沿着墙一直移动）。放大后碰到旁边的画时会自动避让
  - 对齐方式：保持图片比例，或者用拉伸、填充、裁剪占满整数格
  - 旋转和翻转，只影响这幅画，不修改图片文件
  - 画框和背景：可以用任意方块，包括其他模组的。背景还可以选透明、白色或黑色，图片的位置不受背景影响
  - 发光（需要“发光”升级）、贴纸模式、背面可见（需要贴纸模式或透明背景），以及贴近看时像素是锐利还是平滑
  - 右上角的图标是这幅画拥有的升级，鼠标移上去可以查看说明
- 画挂在离它中心最近的实心方块上，这个方块被破坏时画会掉落。移动画时会自动更换。
- 潜行右键会穿过画，作用于后面的方块。例如空手潜行右键，可以打开藏在画后面的箱子。
- 普通破坏会掉落不带图片的画。潜行破坏，或在创造模式下用鼠标中键选取，可以保留图片和样式。升级总是保留。

### 粘贴图片

截图，或在浏览器、文件管理器里复制图片后，在上传界面按 Ctrl+V（macOS 是 Cmd+V）。

Windows 和 macOS 不需要安装任何东西，但 macOS 一次只能粘贴一个复制的文件。Linux 需要先安装剪贴板工具：Wayland 用 `wl-clipboard`，X11 用 `xclip`。

### 画廊

- 可以只看自己上传的、收藏的或最近使用的图片，按时间、名称或上传者排序，并按标签筛选。
- “编辑信息”可以修改图片的名称、标签和默认尺寸，只有上传者和管理员可以使用。已经挂好的画不受影响。
- 标签所有人可见，每张图片最多 8 个。
- 收藏和最近使用保存在服务器上，每位玩家各自独立。

### 屏蔽图片

可以屏蔽某张图片、某位上传者的所有图片、所有不是自己上传的图片，或全部图片。只影响自己看到的画面。

被屏蔽的画在墙上显示为空白画布，在画廊里只显示“已屏蔽”，图片也不会下载。屏蔽名单保存在 `config/vividpaintings_muted.json`，对所有服务器有效。

### 举报图片

看着画按 `I`，或在画廊里右键图片，再点“举报图片”并填写原因。管理员会在审核界面里看到举报。每人对同一张图片只保留最近一次举报。

### 合成

都是无序合成。

| 产物 | 材料 | 效果 |
| --- | --- | --- |
| 复制内容 | 有内容的图片画 + 空白图片画 | 空白画得到相同的图片和样式，原来的画留在合成格里。升级不会被复制 |
| “坚固”升级 | 图片画 + 铁锭 | 不会被弹射物或爆炸直接破坏，但后面的墙没了仍会掉落 |
| “发光”升级 | 图片画 + 荧石粉 | 可以在“外观”里开启发光，在黑暗中也显示原本的颜色，但不会照亮周围 |
| 绘画魔杖 | 图片画 + 木棍 | 快速编辑画 |

### 绘画魔杖

拿在主手使用，潜行右键空气切换模式。

| 模式 | 用法 |
| --- | --- |
| 复制 | 先右键要复制的画，再右键其他画。右键空气可以重新选择 |
| 旋转 | 每次右键画，顺时针旋转 90° |
| 镜像 | 每次右键画，依次切换为水平翻转、垂直翻转、不翻转 |
| 画框 | 先右键一个方块，再右键画 |
| 背景 | 先右键一个方块，再右键画。右键空气依次选择透明、白色、黑色 |
| 移动 | 对着画按住右键拖动，每步 1/16 格 |

服务器和客户端都要安装。

1.16.5 需要 Forge 36.2.20 以上（更早的版本有 Log4j 安全漏洞），用 Java 8 运行即可。

## 权限

| 权限 | 内容 | 没有权限模组时，由哪个选项决定 |
| --- | --- | --- |
| `vividpaintings.upload` | 上传图片 | `uploadPermissionLevel` |
| `vividpaintings.edit.own` | 修改自己挂的画 | `editOwnPermissionLevel` |
| `vividpaintings.edit.others` | 修改别人挂的画，以及没有所有者的画 | `editOthersPermissionLevel` |
| `vividpaintings.delete.others` | 删除别人上传的图片，彻底删除和封禁图片，自己的总能删除 | `deleteOthersPermissionLevel` |
| `vividpaintings.moderate` | 审核图片和处理举报，查看、隐藏和显示别人的图片，编辑它们的信息 | `moderatorPermissionLevel` |
| `vividpaintings.configure` | 修改服务器的配置 | `configurePermissionLevel` |

安装 LuckPerms 等权限模组后由它管理，它没有设置的权限仍按 OP 等级判断。单人游戏和局域网世界的房主总是拥有全部权限，不需要开启作弊。能否破坏画由领地模组决定。

## 管理图片

在画廊里点“审核”，或输入 `/vividpaintings review`，打开审核界面。它有三页：

- **待审核**：开启 `server.reviewUploads` 后，新上传的图片只有上传者和管理员能看到，墙上的画对其他人显示为空白，通过后立即显示。界面里同时显示原图和预览图，原图加载完才能通过，防止用假的预览图蒙混过关。拥有审核权限的玩家上传的图片不需要审核。
- **被举报**：显示举报者和原因，可以保留图片，或删除它。
- **已封禁**：可以解除封禁。

删除有三种：

| 操作 | 效果 |
| --- | --- |
| 删除 | 只删除这一条记录，其他人也上传过的同一张图仍会显示 |
| 彻底删除 | 删除这张图的所有记录和文件，所有使用它的画变为空白 |
| 封禁 | 彻底删除，并禁止再次上传完全相同的文件。修改过的图片是不同的文件，不受影响 |

服务器日志会记录每次上传、审核、举报、删除、封禁和修改配置的操作者，以及上传者的 UUID 和图片的哈希。

## 画质

- 上传的文件原样保存和传输，不重新编码，只删除定位、拍摄设备等隐私信息。
- 近看时显示原始像素；远看时使用按 2 倍逐级缩小的版本，避免闪烁。
- 默认不裁剪、不拉伸，画会自动贴合图片比例。

## 性能

图片被切成 256×256 的小块，只有屏幕上看得见、并且当前距离需要的小块才会进入显存。
所以显存占用取决于屏幕分辨率，而不是图片的大小和数量。
解码在后台线程完成，每帧只上传少量小块。

## 配置

在游戏里修改后立即生效，不需要重启：

- NeoForge：模组列表里选中本模组，点“配置”
- Fabric：安装 [Mod Menu](https://modrinth.com/mod/modmenu) 后在模组列表里打开，没有安装时输入 `/vividpaintings_client config`
- 安装了 [Configured](https://github.com/MrCrayfish/Configured) 时，改为打开它的界面
- 服务器的配置需要 `vividpaintings.configure` 权限，也可以用[指令](#指令)修改

配置保存在 `config/vividpaintings.json`。直接编辑这个文件后，需要重启游戏或服务器才会生效。

| 选项 | 默认值 | 说明 |
| --- | --- | --- |
| `server.reviewUploads` | false | 新上传的图片是否要先由管理员审核 |
| `server.maxImageSide` | 8192 | 图片最大边长（像素） |
| `server.maxMegapixels` | 50 | 图片总像素上限（宽 × 高，单位百万） |
| `server.maxFileMegabytes` | 64 | 单个文件上限，像素少的图片上限更低 |
| `server.maxImagesPerPlayer` | 1000 | 每位玩家的图片数量上限 |
| `server.maxMegabytesPerPlayer` | 1024 | 每位玩家的图片总容量上限 |
| `server.maxMegabytesTotal` | 10240 | 整个服务器的图片总容量上限 |
| `server.uploadPermissionLevel` | 0 | 上传所需的权限等级，0 表示所有人 |
| `server.editOwnPermissionLevel` | 0 | 修改自己的画所需的权限等级 |
| `server.editOthersPermissionLevel` | 2 | 修改别人的画所需的权限等级 |
| `server.deleteOthersPermissionLevel` | 2 | 删除别人的图片，以及彻底删除和封禁所需的权限等级 |
| `server.moderatorPermissionLevel` | 2 | 审核、处理举报，查看、隐藏别人的图片和编辑它们的信息所需的权限等级 |
| `server.configurePermissionLevel` | 2 | 修改服务器配置所需的权限等级 |
| `server.megabytesPerSecondPerPlayer` | 4 | 每位玩家的下载限速 |
| `server.megabytesPerSecondTotal` | 20 | 服务器总下载限速 |
| `server.maxAvoidBlocks` | 2 | 调整尺寸时，画最多移动几格来避让旁边的画（0～8） |
| `client.videoMemoryMegabytes` | 512 | 显存上限，按需占用，不足时自动降低清晰度 |
| `client.diskCacheMegabytes` | 4096 | 本地磁盘缓存上限 |
| `client.tileUploadsPerFrame` | 4 | 每帧最多上传多少小块 |
| `client.smoothCloseUp` | false | 贴近看时是否平滑像素，每幅画可以在“外观”里单独设置 |

图片保存在 `<存档>/vividpaintings/`，没有任何记录引用的文件会自动删除。每位玩家的收藏和最近使用保存在其中的 `players` 文件夹，举报和封禁名单保存在 `reports.json` 和 `banned.json`。客户端缓存在 `<游戏目录>/vividpaintings_cache/`，按服务器分开存放，可以随时删除。

## 指令

只能看到和使用自己有权限的指令，输入时会提示可选的内容。除 `review` 外都可以在服务器控制台使用。

| 指令 | 效果 |
| --- | --- |
| `/vividpaintings review` | 打开审核界面 |
| `/vividpaintings search <文字>` | 按名称或玩家搜索图片，列出它们的哈希 |
| `/vividpaintings delete <哈希>` | 彻底删除图片 |
| `/vividpaintings ban <哈希>` | 彻底删除并封禁图片 |
| `/vividpaintings unban <哈希>` | 解除封禁 |
| `/vividpaintings delete_player <玩家或 UUID> confirm` | 删除某个玩家上传的所有图片，不加 `confirm` 时只显示数量 |
| `/vividpaintings cleanup` | 立即删除服务器上没有用到的文件 |
| `/vividpaintings config [选项] [值]` | 查看或修改服务器的配置，值为 `default` 时恢复默认 |
| `/vividpaintings permission [权限] [等级]` | 查看或修改各项权限需要的等级 |
| `/vividpaintings_client config [选项] [值]` | 查看或修改自己的配置，不加选项时打开配置界面 |
| `/vividpaintings_client clear_cache` | 清理自己电脑上的图片缓存 |

哈希只需要输入开头的至少 6 位。选项的名称不带 `server.` 或 `client.`。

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

设置环境变量 `SELFTEST_ONLY=look` 后，1.21.1 的 `runSelftest` 只检查外观、样式界面和实体查找性能，大约一分半钟；设置为 `move` 时只检查移动画，`items` 只检查物品、魔杖和编辑权限，`wall` 只检查同时显示 50 张大图和重新进入世界，`gallery` 只检查批量上传、画廊和屏蔽，`moderation` 只检查审核、举报、封禁、配置界面和指令，`search` 只测实体查找性能。

默认不安装 Mod Menu 和 Configured。加上 `-PconfigMods` 后，开发时的游戏会带上它们，配合 `SELFTEST_ONLY=config` 可以检查从模组列表打开配置。它们不会打包进模组。

`runSelftest` 从 `fabric/runs/selftest/images` 读取测试图片，截图写到 `<加载器>/runs/selftest/output`。

测试时可以照常使用电脑：游戏窗口会开在所有窗口的后面，不抢焦点，不锁定也不移动鼠标，真实的键盘和鼠标操作也不会影响测试。这由 `testwindow` 实现，所有版本共用。1.7.10 只支持在 Windows 上这样做。

| 目录 | 内容 |
| --- | --- |
| `core` | 所有版本共用的代码和资源，不使用任何 Minecraft 的类，可以单独编译和测试 |
| `testwindow` | 让自动测试的游戏窗口留在后台的 Java agent，只用于开发，不会打包进模组 |
| `common` | 1.21.1 的代码，Fabric 和 NeoForge 共用 |
| `fabric`、`neoforge` | 1.21.1 两个加载器各自的部分 |
| `forge-1.16.5` | 1.16.5 的代码，已冻结 |
| `forge-1.7.10` | 1.7.10 的原型，已完成对 `core` 设计的验证，不发布，已冻结 |
