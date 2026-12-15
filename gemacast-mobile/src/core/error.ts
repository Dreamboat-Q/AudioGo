export enum ErrorCode {
  NETWORK_FAILED_TO_START_DISCOVERY = 'NETWORK_FAILED_TO_START_DISCOVERY',
  NETWORK_FAILED_TO_STOP_DISCOVERY = 'NETWORK_FAILED_TO_STOP_DISCOVERY',
  NETWORK_DISCOVERY_ERROR = 'NETWORK_DISCOVERY_ERROR',
  NETWORK_STREAMER_TIMEOUT = 'NETWORK_STREAMER_TIMEOUT',
  NETWORK_RECONNECT_FAILED = 'NETWORK_RECONNECT_FAILED',
  AUDIO_PLAYBACK_ERROR = 'AUDIO_PLAYBACK_ERROR',
  AUDIO_FAILED_TO_START_PLAYBACK = 'AUDIO_FAILED_TO_START_PLAYBACK',
  AUDIO_FAILED_TO_STOP_PLAYBACK = 'AUDIO_FAILED_TO_STOP_PLAYBACK',
  UNKNOWN_ERROR = 'UNKNOWN_ERROR',
}

export type ErrorOptions = {
  code: ErrorCode;
  message?: string;
  cause?: unknown;
};

export const ERROR_MESSAGES: Record<ErrorCode, string> = {
  [ErrorCode.NETWORK_FAILED_TO_START_DISCOVERY]: '无法启动 UDP 设备发现',
  [ErrorCode.NETWORK_FAILED_TO_STOP_DISCOVERY]: '无法停止 UDP 设备发现',
  [ErrorCode.NETWORK_DISCOVERY_ERROR]: '后台设备发现时发生错误',
  [ErrorCode.NETWORK_STREAMER_TIMEOUT]: '电脑端音频服务无响应，正在尝试重新连接',
  [ErrorCode.NETWORK_RECONNECT_FAILED]: '多次尝试后仍无法重新连接',
  [ErrorCode.AUDIO_PLAYBACK_ERROR]: '音频播放时发生错误',
  [ErrorCode.AUDIO_FAILED_TO_START_PLAYBACK]: '无法启动音频播放',
  [ErrorCode.AUDIO_FAILED_TO_STOP_PLAYBACK]: '无法停止音频播放',
  [ErrorCode.UNKNOWN_ERROR]: '发生未知错误，请查看详情',
};

function localizeErrorMessage(message: string, fallbackCode: ErrorCode): string {
  if (/[\u3400-\u9fff]/.test(message)) return message;
  const normalized = message.toLowerCase();
  if (normalized.includes('already in use')) {
    return '网络端口已被占用，无法启动设备发现。请关闭占用端口的程序后重试。';
  }
  if (normalized.includes('timed out') || normalized.includes('timeout')) {
    return '连接超时，请检查网络后重试。';
  }
  if (normalized.includes('connection refused')) {
    return '无法连接到电脑端，请确认电脑端 Audio-Go 已启动。';
  }
  if (normalized.includes('network is unreachable') || normalized.includes('no route to host')) {
    return '网络不可达，请确认手机和电脑连接到同一局域网。';
  }
  if (normalized.includes('permission denied')) {
    return '权限不足，无法完成此操作。';
  }
  if (normalized.includes('invalid ip')) {
    return 'IP 地址无效，请检查后重试。';
  }
  if (normalized.includes('failed to bind')) {
    return '本地网络端口绑定失败，请检查端口占用情况。';
  }
  if (normalized.includes('authentication failed')) {
    return '设备身份验证失败，请重新配对。';
  }
  return ERROR_MESSAGES[fallbackCode];
}

export class GemaCastError extends Error {
  public readonly code: ErrorCode;
  public readonly userMessage: string;

  constructor(options: ErrorOptions) {
    super(options.message ?? ERROR_MESSAGES[options.code], {
      cause: options.cause,
    });

    this.name = 'GemaCastError';
    this.code = options.code;
    this.userMessage = options.message
      ? localizeErrorMessage(options.message, this.code)
      : ERROR_MESSAGES[this.code];
  }

  public static failedToStartDiscovery(error: unknown) {
    let message = ERROR_MESSAGES[ErrorCode.NETWORK_FAILED_TO_START_DISCOVERY];
    if (typeof error === 'string' && error.includes('already in use')) {
      message = '网络端口已被占用，无法启动设备发现。请关闭占用端口的程序后重试。';
    }
    return new GemaCastError({
      code: ErrorCode.NETWORK_FAILED_TO_START_DISCOVERY,
      message,
      cause: error,
    });
  }

  public static failedToStopDiscovery(error: unknown) {
    return new GemaCastError({
      code: ErrorCode.NETWORK_FAILED_TO_STOP_DISCOVERY,
      message: ERROR_MESSAGES[ErrorCode.NETWORK_FAILED_TO_STOP_DISCOVERY],
      cause: error,
    });
  }

  public static discoveryError(error: unknown) {
    return new GemaCastError({
      code: ErrorCode.NETWORK_DISCOVERY_ERROR,
      message: ERROR_MESSAGES[ErrorCode.NETWORK_DISCOVERY_ERROR],
      cause: error,
    });
  }

  public static playbackError(error: unknown) {
    return new GemaCastError({
      code: ErrorCode.AUDIO_PLAYBACK_ERROR,
      message: ERROR_MESSAGES[ErrorCode.AUDIO_PLAYBACK_ERROR],
      cause: error,
    });
  }

  public static failedToStartPlayback(error: unknown) {
    return new GemaCastError({
      code: ErrorCode.AUDIO_FAILED_TO_START_PLAYBACK,
      message: ERROR_MESSAGES[ErrorCode.AUDIO_FAILED_TO_START_PLAYBACK],
      cause: error,
    });
  }

  public static failedToStopPlayback(error: unknown) {
    return new GemaCastError({
      code: ErrorCode.AUDIO_FAILED_TO_STOP_PLAYBACK,
      message: ERROR_MESSAGES[ErrorCode.AUDIO_FAILED_TO_STOP_PLAYBACK],
      cause: error,
    });
  }

  public static streamerTimeout() {
    return new GemaCastError({
      code: ErrorCode.NETWORK_STREAMER_TIMEOUT,
    });
  }

  public static reconnectFailed() {
    return new GemaCastError({
      code: ErrorCode.NETWORK_RECONNECT_FAILED,
    });
  }

  public static from(error: unknown, fallbackCode = ErrorCode.UNKNOWN_ERROR) {
    if (error instanceof GemaCastError) {
      return error;
    }

    if (error instanceof Error) {
      return new GemaCastError({
        code: fallbackCode,
        message: error.message,
        cause: error,
      });
    }

    return new GemaCastError({
      code: fallbackCode,
      message: String(error),
    });
  }
}
