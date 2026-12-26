<p align="center">
  <img src="screenshots/icon.png" width="120" alt="工程水印相机图标" />
</p>

<h1 align="center">工程水印相机 · Android</h1>

<p align="center">
  版本 1.0.7（versionCode 107） · 包名 com.sy.camera · 兼容原工程水印相机覆盖安装
  <br/>
  <a href="README_en.md">English README</a>
</p>

基于 engCamera 界面布局二次开发的工程水印相机，完整对接原 `com.sy.camera` 后台。保留 engCamera 的取景、拼图、相册与设置交互，水印卡与业务能力对齐老版工程水印相机，并使用旧签名以保证可直接覆盖安装。

![主界面](screenshots/主界面.png)

## 版本与更新

「设置 → 关于」实时显示当前版本（版本名 + versionCode），并直接对接后台版本接口 `GET /api/v1/version/check?version_code=<当前版本码>`：

- 显示当前线路与版本校验状态，点击「检查更新」可随时联网核对，不依赖每日缓存；
- 后台发布新版本后展示版本号、更新说明与「强制更新」标记，点击「下载并安装」按主/备下载地址顺序自动切换下载并拉起安装；
- 已是最新时显示「当前已是最新版本」；后台地址不可达时给出明确失败提示。

## 核心功能

- **原版工程水印**：沿用老项目 `WatermarkView` 与「工作记录」蓝头默认卡片；支持模板库、个人/团队模板、后台字段与自定义字段；右下角独立烧录 16 位 HMAC 防伪码与验真入口，卡片内不重复。
- **防伪码离线续传**：未登录或断网拍照时本地落盘防伪票据并去重，恢复联网/登录后自动上报 `/api/v1/antifake/report`。
- **个人 / 团队模式**：登录默认个人模式，个人入口置顶；团队模式下锁定后台模板并提示，禁止误切本地模板库；后台项目字段支持搜索补全、自定义输入与一键清空。
- **施工拍照 / 验收拍照**：团队模式下取景页左上角胶囊一键切换，按团队记忆保存场景；对接后台 `template_config.acceptance_title` 与上传 `source=construction|acceptance`，其余模板配置共用一套。
- **安全交底**：登录后工程组面板进入，支持在线拍照、施工人员标签、批次上传与补传；底栏为中央大圆快门，缩略图支持点开放大。
- **位置与 EXIF**：定位始终在后台获取，经纬度开关只控制水印上是否显示文字；原片 EXIF GPS 始终保留；支持导航二维码与经纬度导航跳转。
- **相册与拼图**：相册图片补加水印、多图拼图模板与自定义字段；所有图片查看器支持左右滑动与双击缩放。
- **后台线路**：内置「主线路 / 备用 / 组网」三条线路，可在工作台切换或修改自定义地址；界面仅展示线路名称，不暴露后台 URL。

![工程组](screenshots/工程组.png) ![水印编辑器](screenshots/水印编辑器.png)

## 后台对接

业务请求走 `/api/v1/*`，使用后台下发的裸 `token`；`401/402` 自动清除登录态。主要接口覆盖登录注册、团队与项目档案、素材上传与查询、模板管理、安全交底、防伪码上报与验真、版本检查、超管授权。

## 构建与安装

```bash
# 正式覆盖版（com.sy.camera / 1.0.7 / 旧签名 CN=123456）
./gradlew assembleRelease --offline

# 共存测试版（com.sy.camera.test / 1.0.7-test，可与正式版同时安装）
./gradlew assembleRelease -Pcoexist=true --offline
```

产物位于 `app/build/outputs/apk/release/app-release.apk`；共存版可另存为 `gcCamera-coexist-test.apk`。Release 已启用 R8 代码压缩，未开启资源收缩，安装包约 15 MB（字体资源约占 9 MB）。

源码包名保持 `com.engcamera`，通过 `applicationId` 切换正式/共存包名；签名配置见 `gradle.properties` 与 `local.properties`，请勿提交私钥文件。

## 目录说明

- `app/src/main/java/com/engcamera/camera`：相机取景、拍照确认、设置抽屉与「关于」版本页
- `app/src/main/java/com/engcamera/legacy`：老项目水印桥接、字段编辑与模板构建
- `app/src/main/java/com/sy/camera`：老项目移植的 `WatermarkView`、防伪码算法、坐标转换与偏好工具
- `app/src/main/java/com/engcamera/backend`：后台 API、上传队列、防伪队列与版本下载安装
- `app/src/main/java/com/engcamera/workspace`：工作台（账号、团队、素材、安全交底、同步、超管授权）
- `app/src/main/java/com/engcamera/util`：EXIF GPS、地图导航与图片滑动查看器

## License

[MIT](LICENSE)

内置的 Noto Sans SC 字体采用 [SIL Open Font License 1.1](app/src/main/assets/fonts/OFL-NotoSansSC.txt)。
