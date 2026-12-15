import { describe, it, expect } from 'bun:test';
import { HELP_CONTENT } from './help-content';

describe('first-release wireless-only help text', () => {
  it('does not describe a wired preset or USB/ADB transport as supported', () => {
    expect(HELP_CONTENT['buffer-preset'].body).not.toContain('有线');
    expect(HELP_CONTENT['connection-mode'].body).toContain('不支持 USB、ADB、RNDIS');
  });

  it('explains discovery-based reconnect without fixed-IP maintenance', () => {
    const reconnectHelp = HELP_CONTENT['auto-reconnect'].body;
    expect(reconnectHelp).toContain('重新发现已配对的电脑');
    expect(reconnectHelp).toContain('不需要每天手动修改 IP');
    expect(reconnectHelp).toContain('首次连接新电脑仍需在电脑端确认配对');
  });
});
