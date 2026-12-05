import { ref } from 'vue'

export type Language = 'en' | 'zh-CN'

const messages = {
  'meta.title': ['Audio-Go — Windows PC audio to Android over Wi-Fi / LAN', 'Audio-Go — 通过 Wi-Fi / 局域网将 Windows 电脑音频传到 Android'],
  'meta.ogTitle': ['Audio-Go — PC audio over Wi-Fi / LAN', 'Audio-Go — 通过 Wi-Fi / 局域网传输电脑音频'],
  'meta.ogDescription': [
    'Low-latency Windows PC-to-Android audio streaming over Wi-Fi / LAN. USB, ADB and wired connection paths are not supported.',
    '通过 Wi-Fi / 局域网将 Windows 电脑音频低延迟传输到 Android。不支持 USB、ADB 或有线连接方式。',
  ],
  'meta.description': [
    'Audio-Go streams Windows desktop or application audio to Android over Wi-Fi / LAN. Windows sender and Android player only; no USB, ADB or wired transport.',
    'Audio-Go 通过 Wi-Fi / 局域网将 Windows 桌面或应用程序音频传输到 Android。仅支持 Windows 发送端和 Android 播放端，不支持 USB、ADB 或有线传输。',
  ],
  'nav.features': ['Features', '功能'],
  'nav.demo': ['How it works', '使用方式'],
  'nav.download': ['Download', '下载'],
  'nav.source': ['Source', '源码'],
  'language.toChinese': ['简体中文', '简体中文'],
  'language.toEnglish': ['English', 'English'],
  'hero.title': ['Stream your Windows PC audio to Android', '将 Windows 电脑音频无线传输到 Android'],
  'hero.subtitle': ['Low-latency playback over Wi-Fi / LAN', '通过 Wi-Fi / 局域网实现低延迟播放'],
  'hero.download': ['Download', '下载'],
  'hero.source': ['View the source', '查看源代码'],
  'hero.free': ['Free and open source.', '免费开源。'],
  'hero.windows': ['Windows', 'Windows'],
  'hero.capture': ['Audio capture', '音频采集'],
  'hero.android': ['Android', 'Android'],
  'features.eyebrow': ['Current feature set', '当前功能'],
  'features.title': ['What Audio-Go does', 'Audio-Go 能做什么'],
  'features.subtitle': ['Windows sends audio; Android receives and plays it over Wi-Fi / LAN.', 'Windows 负责发送音频，Android 通过 Wi-Fi / 局域网接收并播放。'],
  'features.phones.title': ['Multiple phones', '多台手机同时播放'],
  'features.phones.body': ['Connect more than one Android phone. Each phone keeps its own playback, audio source, bitrate and buffer settings.', '可同时连接多台 Android 手机。每台手机都有独立的播放状态、音源、码率和缓冲设置。'],
  'features.phones.tag': ['Independent playback', '独立播放'],
  'features.wifi.title': ['Wi-Fi / LAN only', '仅支持 Wi-Fi / 局域网'],
  'features.wifi.body': ['The PC and phone use the same reachable wireless network. Phone hotspots are supported; manual IP is an alternate discovery method.', '电脑和手机连接到彼此可访问的同一无线网络即可。支持手机热点；手动输入 IP 只是另一种设备发现方式。'],
  'features.wifi.tag': ['No cable connection modes', '不支持有线连接方式'],
  'features.buffer.title': ['Adaptive playback buffer', '自适应播放缓冲'],
  'features.buffer.body': ['The player monitors packet arrival patterns and adjusts its jitter-buffer target to balance smooth playback and delay.', '播放器监测数据包到达情况，并动态调整抖动缓冲目标，在播放稳定性和延迟之间取得平衡。'],
  'features.buffer.tag': ['Adaptive and fixed presets', '自适应与固定预设'],
  'features.pairing.title': ['Authenticated pairing', '身份验证与配对'],
  'features.pairing.body': ['Initial pairing compares a six-digit code. The control channel uses TLS and a stored device identity for later reconnection.', '首次配对时需要核对六位验证码。控制通道使用 TLS，设备身份会被保存，方便之后重新连接。'],
  'features.capture.title': ['Desktop or one application', '桌面或单个应用音频'],
  'features.capture.body': ['Capture the Windows desktop mix or an individual application. Phones selecting the same source can share capture.', '可以采集 Windows 桌面混音，也可以只采集某个应用程序。同一音源可由多台手机共享采集。'],
  'features.quality.title': ['Audio quality controls', '音质与播放控制'],
  'features.quality.body': ['Choose Opus or uncompressed PCM, adjust bitrate and gain, and optionally match phone volume to the PC.', '可选择 Opus 或未压缩 PCM，调整码率和增益，也可以选择让手机音量跟随电脑。'],
  'features.pairing.tag': ['TLS control channel', 'TLS 控制通道'],
  'features.capture.tag': ['Windows audio capture', 'Windows 音频采集'],
  'features.quality.tag': ['Per-phone controls', '每台手机独立控制'],
  'features.spec1': ['48 kHz stereo', '48 kHz 立体声'],
  'features.spec2': ['10 ms production frames', '正式音频帧长 10 ms'],
  'features.spec3': ['Opus or PCM', 'Opus 或 PCM'],
  'demo.eyebrow': ['How it works', '使用方式'],
  'demo.title': ['A wireless PC-to-phone audio path', '建立电脑到手机的无线音频链路'],
  'demo.subtitle': ['No USB, ADB or wired tether connection is supported.', '不支持 USB、ADB 或有线网络共享连接。'],
  'demo.step1.title': ['Install the Windows and Android apps', '安装 Windows 和 Android 应用'],
  'demo.step1.body': ['Start the desktop sender on Windows and open the player on your Android phone.', '在 Windows 电脑上启动发送端，并在 Android 手机上打开播放器。'],
  'demo.step2.title': ['Join the same Wi-Fi / LAN', '连接到同一个 Wi-Fi / 局域网'],
  'demo.step2.body': ['Both devices must be on the same reachable wireless network. A phone hotspot also works when both devices join it.', '两台设备必须连接到彼此可访问的同一无线网络。也可以开启手机热点，再让电脑和手机都连接该热点。'],
  'demo.step3.title': ['Pair once, then connect', '首次配对后即可连接'],
  'demo.step3.body': ['Compare the six-digit code on both devices and approve the initial pairing. The phone can reconnect over the same LAN.', '核对两台设备上显示的六位验证码并完成首次授权。之后手机可通过同一局域网重新连接。'],
  'demo.step4.title': ['Choose audio and play', '选择音源并开始播放'],
  'demo.step4.body': ['Select the Windows desktop mix or an individual application, then adjust playback and quality settings on the phone.', '选择 Windows 桌面混音或某个应用程序，再通过手机调整播放和音质设置。'],
  'demo.note': ['Audio runs over Wi-Fi / LAN UDP. Manual IP entry only changes how the PC is discovered; it does not add another transport.', '音频通过 Wi-Fi / 局域网 UDP 传输。手动输入 IP 只会改变电脑的发现方式，不会增加其他传输路径。'],
  'download.eyebrow': ['Development builds', '开发测试版本'],
  'download.title': ['Windows + Android test packages', 'Windows + Android 测试包'],
  'download.subtitle': ['This repository has not published a public stable release yet. The current packages are CI test artifacts.', '本仓库尚未发布正式稳定版。当前提供的是持续集成生成的测试构建产物。'],
  'download.note': ['Open the latest successful Test Builds workflow and download its artifacts. Workflow artifacts may require a GitHub sign-in and are not permanent release downloads.', '打开最近一次成功的 Test Builds 工作流并下载构建产物。下载工作流产物可能需要登录 GitHub；这些文件不是永久发布下载。'],
  'download.android.title': ['Android player', 'Android 播放端'],
  'download.android.platform': ['Android 8.0+ · ARM64 debug APK', 'Android 8.0+ · ARM64 调试 APK'],
  'download.android.body': ['The current CI artifact is a debug APK for development and coordinated playback acceptance.', '当前持续集成产物是用于开发和联合播放验收的调试 APK。'],
  'download.android.button': ['Find Android APK', '查找 Android APK'],
  'download.windows.title': ['Windows sender', 'Windows 发送端'],
  'download.windows.platform': ['Windows 10+ · x64', 'Windows 10+ · x64'],
  'download.windows.body': ['The current CI artifact is a portable Windows x64 test folder containing the desktop executable.', '当前持续集成产物是包含桌面程序的 Windows x64 便携测试文件夹。'],
  'download.windows.button': ['Find Windows test build', '查找 Windows 测试构建'],
  'faq.eyebrow': ['FAQ', '常见问题'],
  'faq.title': ['Common questions', '常见问题解答'],
  'faq.discovery.q': ['The phone cannot find my PC', '手机找不到电脑怎么办？'],
  'faq.discovery.a': ['Both devices must be on the same reachable Wi-Fi/LAN. Guest Wi-Fi, VPNs and router client isolation can hide the PC. Confirm Audio-Go is running and allow UDP 23555-23556 plus TCP 23559 through the Windows firewall. If discovery fails, enter the PC address manually while staying on the same network.', '两台设备必须连接到彼此可访问的同一 Wi-Fi/局域网。访客 Wi-Fi、VPN 或路由器的无线终端隔离可能导致手机看不到电脑。请确认 Audio-Go 正在运行，并在 Windows 防火墙中允许 UDP 23555–23556 和 TCP 23559。自动发现失败时，可以在保持同一网络连接的前提下手动输入电脑 IP。'],
  'faq.latency.q': ['Does the latency number show total speaker delay?', '界面上的延迟数字代表从电脑到扬声器的总延迟吗？'],
  'faq.latency.a': ['No. The displayed value is a partial path estimate based on phone buffering, RTT/2 and the granted Android output queue. It does not fully measure Windows capture/encoding, decoder delay, the final DAC or Bluetooth output. RTT/2 assumes approximate path symmetry.', '不是。当前数值只是部分链路估算，依据包括手机缓冲、RTT/2 和 Android 获准的输出队列容量。它没有完整测量 Windows 采集与编码、解码器延迟、最终 DAC 或蓝牙输出延迟。RTT/2 还假设网络双向路径大致对称。'],
  'faq.screen.q': ['Why can buffering increase when the phone screen turns off?', '为什么手机熄屏后缓冲可能会增加？'],
  'faq.screen.a': ['Some Android devices batch Wi-Fi packets more heavily in screen-off or power-saving states. The adaptive jitter buffer may grow to avoid dropouts. The exact behaviour depends on the phone, Wi-Fi chipset and vendor power policy.', '部分 Android 设备在熄屏或省电状态下会更集中地批量处理 Wi-Fi 数据包。为了避免断续播放，自适应抖动缓冲可能会增大。具体表现取决于手机型号、Wi-Fi 芯片和厂商电源策略。'],
  'faq.pairing.q': ['Why is there a six-digit pairing step?', '为什么需要六位数配对？'],
  'faq.pairing.a': ['The code lets you compare the pairing exchange on the PC and phone before authorizing the phone. After approval, the phone stores the PC identity so normal reconnects do not require repeating the initial pairing.', '验证码用于在授权手机之前，核对电脑和手机上的配对信息。首次批准后，手机会保存电脑身份，之后正常重连无需重复首次配对。'],
  'faq.encryption.q': ['Is the audio encrypted?', '音频是否经过加密？'],
  'faq.encryption.a': ['The control channel uses TLS and device authentication. The real-time UDP audio packets are not encrypted or authenticated, so use a trusted Wi-Fi/LAN. Pairing protects control access; it does not add confidentiality to the audio datagrams.', '控制通道使用 TLS 和设备身份验证。实时 UDP 音频数据包目前没有加密或身份验证，因此请使用可信的 Wi-Fi/局域网。配对保护的是控制访问，不会为音频数据报提供机密性保护。'],
  'faq.transport.q': ['Can I connect by USB, ADB or Ethernet tethering?', '可以通过 USB、ADB 或网线共享网络连接吗？'],
  'faq.transport.a': ['No. Audio-Go supports Wi-Fi/LAN only, including a phone hotspot when both devices are connected to the same wireless network. Manual IP entry is only another way to discover the same wireless peer.', '不可以。Audio-Go 只支持 Wi-Fi/局域网，包括让电脑和手机连接到同一个手机热点。手动输入 IP 只是发现同一无线网络中设备的另一种方式。'],
  'faq.microphone.q': ['Does the current version send phone microphone audio to Windows?', '当前版本支持把手机麦克风声音传到 Windows 吗？'],
  'faq.microphone.a': ['That feature is deferred. Phone-microphone-to-Windows streaming and virtual-microphone output will be reconsidered only after the current playback work, automated checks and the coordinated Windows + Android device-acceptance pass are complete.', '该功能目前暂缓。只有在当前播放功能、自动化检查，以及 Windows + Android 联合实体设备验收全部完成后，才会重新考虑手机麦克风到 Windows 的传输和虚拟麦克风输出。'],
  'faq.platforms.q': ['Are macOS, Linux or iOS supported?', '支持 macOS、Linux 或 iOS 吗？'],
  'faq.platforms.a': ['No. The delivery targets are Windows desktop and Android. Other platforms are outside the project scope.', '不支持。项目交付目标只有 Windows 桌面端和 Android，其他平台不在当前项目范围内。'],
  'footer.description': ['Windows desktop audio to Android over Wi-Fi / LAN. USB, ADB and other wired connection paths are not supported.', '通过 Wi-Fi / 局域网将 Windows 桌面音频传输到 Android。不支持 USB、ADB 或其他有线连接方式。'],
  'footer.project': ['Project', '项目'],
  'footer.source': ['Source on GitHub', 'GitHub 源码'],
  'footer.testBuilds': ['CI test builds', 'CI 测试构建'],
  'footer.issue': ['Report an issue', '反馈问题'],
  'footer.page': ['On this page', '页面导航'],
  'footer.features': ['Features', '功能'],
  'footer.how': ['How it works', '使用方式'],
  'footer.development': ['Development builds', '开发测试版'],
  'footer.faq': ['FAQ', '常见问题'],
  'footer.platform': ['Windows sender · Android player · Wi-Fi / LAN only', 'Windows 发送端 · Android 播放端 · 仅 Wi-Fi / 局域网'],
  'footer.download': ['Test builds', '测试构建'],
  'footer.sourceButton': ['Source', '源码'],
} as const

export type MessageKey = keyof typeof messages

const STORAGE_KEY = 'audio-go-language'

function getInitialLanguage(): Language {
  if (typeof window === 'undefined') return 'en'

  try {
    const saved = window.localStorage.getItem(STORAGE_KEY)
    if (saved === 'en' || saved === 'zh-CN') return saved
  } catch {
    // Storage may be unavailable in private or restricted browsing contexts.
  }

  return window.navigator.language.toLowerCase().startsWith('zh') ? 'zh-CN' : 'en'
}

export const language = ref<Language>(getInitialLanguage())

export function setLanguage(next: Language): void {
  language.value = next
  if (typeof document !== 'undefined') {
    document.documentElement.lang = next
  }
  if (typeof window !== 'undefined') {
    try {
      window.localStorage.setItem(STORAGE_KEY, next)
    } catch {
      // The in-memory choice still works when storage is unavailable.
    }
  }
}

export function toggleLanguage(): void {
  setLanguage(language.value === 'en' ? 'zh-CN' : 'en')
}

export function useLanguage() {
  const text = (key: MessageKey): string => messages[key][language.value === 'en' ? 0 : 1]
  return { language, text, toggleLanguage }
}
