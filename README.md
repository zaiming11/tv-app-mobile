# 客厅影院 · Android 手机版

客厅影院电视版的独立手机版。继续使用原生 Android Java / Android Views、系统播放器和原有 TVBox 引擎；不需要账号。**支持 Android 10（API 29）及以上。** 与原电视版是两个独立应用，不共用安装包或观看记录。

- [从 Netlify 下载 APK](https://livingroom-cinema-mobile.netlify.app/updates/LivingRoomCinema-Mobile.apk)
- [GitHub Releases](https://github.com/zaiming11/tv-app-mobile/releases)

## 在手机上使用

- **首页**：切换资源和站点，查看「继续观看」，滑动分类后从海报网格选片。点进影片可切换线路和选择剧集。
- **记录**：查看本机与点播记录、续播或批量删除。删除记录不会删除本机视频文件。
- **搜索**：可在当前站点搜索，也可选择跨站搜索。
- **直播**：优先打开上次成功播放的频道。轻点画面选台，上下滑换台、左右滑换线路，长按打开设置。
- **更多**：管理点播和直播片源、导入配置、网盘登录、检查更新；右上角的「本机视频」打开系统影库和文件选择器。

播放默认打开竖屏普通模式。轻点画面显示进度和图标控制。点右下角图标内带「竖」或「横」的按钮，直接进入对应全屏；再次点亮起的按钮退出全屏。全屏点锁形图标可关闭控件并禁用画面手势；点一下画面，再点「解锁屏幕」即可恢复。点播支持暂停、前后跳 10 秒、拖动进度；画面左侧上下滑调亮度，右侧上下滑调媒体音量，左右滑跳转。多集点播可在播放器直接选集或切换上一集、下一集，竖屏和横屏全屏也都支持；切集保留当前方向。「线路」可在普通播放和全屏中切换。线路超时或不可用时会尝试同一集（直播为同一频道）的可用备用线路。第三方片源和插件由各自的提供者维护，不保证可用；脚本和插件仅建议使用可信来源。

### 缓冲与离线缓存

- 网络点播采用 Media3，单次播放向前缓冲最多 5 分钟，并根据设备内存限制实际缓冲量。进度条会显示已缓冲的范围。
- 点播放页顶部的下载图标可缓存整集。默认仅在非计费 Wi‑Fi 下缓存；在「更多 → 缓存设置」可选「Wi‑Fi 和移动数据」。缓存时显示进度，再次点图标可取消。退出播放器、切集、换线路或允许的网络不可用时会停止未完成的缓存，不在后台下载。
- 已缓存的节目可以从「观看记录」离线打开，也可以通过已完成图标删除缓存。缓存总量最多 3 GiB；直播和不支持保存的片源不提供离线下载。

## 构建与发布

使用 JDK 17+、Android SDK 34+ 和兼容的 Android Build Tools。沿用电视版的 AAPT2 → javac → D8 → apksigner 工具链，不需要 Gradle 或 HBuilderX。构建脚本根据 `tools/media3-lock.json` 获取并校验点播依赖。第三方许可位于 `app/src/main/assets`。

```powershell
$env:JAVA_HOME = 'C:\path\to\jdk'
$env:ANDROID_HOME = 'C:\path\to\Android\Sdk'
.\tools\build.ps1
```

本地调试产物是 `output/LivingRoomCinema-Mobile.apk`。正式发布时升高 `versionCode` 和 `versionName`，设置 `MOBILE_RELEASE_KEYSTORE` 与 `MOBILE_RELEASE_PASSWORD`，用同一把 `mobile-release` 私钥签名：

```powershell
.\tools\build.ps1 -Release
node .\tools\stage-release.mjs '本次更新说明'
```

1. 将 `output/release/LivingRoomCinema-Mobile.apk`、`output/release/SHA256SUMS.txt` 与 `updates/version.json` 作为 `v<versionName>` 的 GitHub Release 附件。
2. 将 `output/netlify` 作为静态目录部署到手机版 Netlify 站点 `livingroom-cinema-mobile`。首次下载与应用内更新使用同一个 APK；不能把其他应用的发布目录部署到该站点。
3. 发布后核对线上 `/updates/version.json` 的 `androidMobile` 条目，以及下载 APK 的大小和 SHA-256 是否与本地一致。发布签名和密码不可提交到仓库；请单独备份。

应用在「更多 → 应用更新」默认先检查 Netlify，GitHub Releases 可作为备用。自动检查默认开启：启动时及每 30 分钟前台运行期间查询新版本，播放时不弹窗。弹窗显示更新说明，可选择「更新」「忽略」（仅此版本）或「稍后提醒」（24 小时后）。下载后核对大小、SHA-256、包名、版本和签名，最终由 Android 系统提示确认安装。点播和直播源目录仍沿用原电视版的共享 Netlify 目录，不受 APK 更新站点影响。
