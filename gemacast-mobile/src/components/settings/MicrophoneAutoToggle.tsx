import { useSettingsController } from '../../controllers';
import { Toggle } from '../shared/Toggle';

export function MicrophoneAutoToggle() {
  const { settings, update } = useSettingsController();

  return (
    <Toggle
      id="setting-microphone-auto-start"
      checked={settings.microphoneAutoStart}
      onChange={(checked) => update({ microphoneAutoStart: checked })}
    />
  );
}
