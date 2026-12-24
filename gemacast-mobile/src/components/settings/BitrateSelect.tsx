import { useState } from 'react';
import { settingsController, useSettingsController } from '../../controllers';
import { CustomSelect, type SelectOption } from '../shared/CustomSelect';
import type { BitratePreset } from '../../core/types';

const BITRATE_OPTIONS: SelectOption<BitratePreset>[] = [
  { value: '10', label: '10 Kbps', description: '语音音质' },
  { value: '24', label: '24 Kbps', description: '较低音质' },
  { value: '32', label: '32 Kbps', description: '调频广播音质' },
  { value: '64', label: '64 Kbps', description: '标准音质' },
  { value: '96', label: '96 Kbps', description: '较好音质' },
  { value: '128', label: '128 Kbps — 高音质（默认）', description: '适合大多数场景' },
  { value: '256', label: '256 Kbps', description: '极高音质' },
  { value: '450', label: '450 Kbps', description: '近乎无损' },
  { value: '512', label: '512 Kbps', description: 'Opus 最高音质' },
  {
    value: 'raw',
    label: '未压缩 PCM',
    description: '无编码压缩路径 — 带宽占用很高',
  },
  { value: 'custom', label: '自定义码率', description: '自行指定码率' },
];

const FLOOR_OPTIONS: SelectOption<string>[] = [
  {
    value: '0',
    label: '不限制（跟随码率自适应）',
    description: 'CPU 吃紧时允许降到低码率换取流畅',
  },
  { value: '48', label: '48 Kbps', description: '最低也要保住可听的人声' },
  { value: '64', label: '64 Kbps', description: '常用下限，明显好于 48K' },
  { value: '96', label: '96 Kbps', description: '音质优先，CPU 紧张时可能增加丢包风险' },
  { value: '128', label: '128 Kbps', description: '接近默认高音质，最费 CPU' },
];

export function BitrateSelect() {
  const { settings } = useSettingsController();
  const [customKbps, setCustomKbps] = useState(String(settings.customBitrateKbps));

  const handleSelect = (value: BitratePreset) => {
    void settingsController.selectBitrate(value);
  };

  const applyCustom = () => {
    void settingsController.applyCustomBitrate(customKbps);
  };

  const options = BITRATE_OPTIONS.map((opt) => {
    if (opt.value === 'custom' && settings.bitratePreset === 'custom') {
      return {
        ...opt,
        label: `自定义 - ${settings.customBitrateKbps} Kbps`,
      };
    }
    return opt;
  });

  return (
    <div>
      <CustomSelect
        id="setting-bitrate"
        options={options}
        value={settings.bitratePreset}
        onChange={handleSelect}
      />

      <div className="mt-2">
        <div className="mb-1 text-[0.9rem] font-medium text-muted-foreground">音质下限</div>
        <CustomSelect
          id="setting-bitrate-floor"
          options={FLOOR_OPTIONS}
          value={String(settings.minBitrateKbps)}
          onChange={(value) => {
            void settingsController.update({ minBitrateKbps: Number(value) });
          }}
        />
      </div>

      {settings.bitratePreset === 'custom' && (
        <div className="mt-2 flex items-center gap-2 animate-[fade-in_200ms_ease-out]">
          <input
            type="number"
            value={customKbps}
            onChange={(e) => setCustomKbps(e.target.value)}
            placeholder="128"
            min={6}
            max={512}
            className="flex-1 mr-1 rounded-sm border border-border bg-background px-2 py-1 text-left text-base text-foreground outline-none focus:border-primary focus:ring-1 focus:ring-primary"
          />
          <span className="text-[0.9rem] font-medium text-muted-foreground">Kbps</span>
          <button
            type="button"
            className="rounded-md bg-primary px-[0.9rem] py-[0.45rem] text-[0.85rem] font-semibold text-primary-foreground transition-opacity hover:opacity-90 active:opacity-80 disabled:cursor-not-allowed disabled:opacity-40"
            onClick={applyCustom}
            disabled={
              !customKbps ||
              !Number.isInteger(Number(customKbps)) ||
              Number(customKbps) < 6 ||
              Number(customKbps) > 512
            }
          >
            应用
          </button>
        </div>
      )}
    </div>
  );
}
