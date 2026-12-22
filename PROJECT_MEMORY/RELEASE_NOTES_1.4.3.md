# AudioGo 1.4.3

本次是电脑端声音修复：解决电脑默认播放设备切换后，电脑和手机都听不到声音的问题。

## 修复内容

- **默认播放设备被临时设备占用**：电脑重启/登录时，妙想桌面等程序可能临时创建「远程音频」设备并成为系统默认输出，AudioGo 如果此时启动，会绑定到这个临时设备。设备消失后系统默认输出回到 Mi TV / 扬声器，但 AudioGo 仍在采集已经失效的旧设备，手机只能收到静音包。
- **新增桌面采集设备监视**：WASAPI 桌面回环采集现在每 500 ms 检查当前默认输出设备；发现默认设备切换、临时设备消失或默认设备暂时不可用时，立即触发采集恢复，自动重新绑定到新的默认输出，不踢掉正在连接的手机。
- 日志会明确记录 `[WASAPI] Default output device changed; restarting desktop loopback capture` 以及切换前后的设备，便于排查。
- 同时修复：启动时日志会记录实际使用的输出设备名称，不再显示 `<name unavailable>`。

## 说明

- AudioGo 不会主动修改 Windows 默认播放设备，也不会切换 Mi TV 输出；Mi TV 仍是电视音响，静音时眼镜独播、取消静音时音响播放，原有用法不受影响。修复只负责让采集跟随系统当前的默认输出，避免默认设备变化后一直采集失效设备。
- 当前电脑只有 Mi TV 一个启用的物理播放设备；Realtek USB 音频等其它物理端点已处于禁用/未连接状态，Virtual Cable 虚拟端点保留给麦克风使用，不会被 AudioGo 设为默认输出。
- 1.4.3 与 1.4.2 的手机端协议完全兼容，APK 同步更新版本号。

## 下载

- Windows：下载 `AudioGo-1.4.3-Setup.exe` 覆盖安装；绿色版 `AudioGo-1.4.3-portable.exe`。
- Android：下载 `AudioGo-1.4.3-android-arm64.apk` 覆盖安装（同一发布签名）。
## 校验

- `AudioGo-1.4.3-Setup.exe`：4,800,182 B，SHA256 `B54EEAAC7ACFF4B5EED8FC64250F30D7E59C6D621F3A271D67511DFFE91FAB85`
- `AudioGo-1.4.3-portable.exe`：11,915,264 B，SHA256 `7FF8122E2B75556488DF6A016A61CE26A45DF15D168524C8D6C7797BBFA37E82`
- `AudioGo-1.4.3-android-arm64.apk`：19,793,520 B，SHA256 `210CD7AB3D9F45B3353186865DAF5C9887ADCDA272F5EB6CBEA7859B17CA5CDD`