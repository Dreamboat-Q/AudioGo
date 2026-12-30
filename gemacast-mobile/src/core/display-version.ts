/**
 * Public AudioGo version labels always use two numeric parts (`4.7`), even
 * though Cargo/Tauri keep an internal semantic version (`4.7.0`) for tooling.
 */
export function displayVersion(version: string): string {
  const match = /^v?(\d+)\.(\d+)/.exec(version.trim());
  return match ? `${match[1]}.${match[2]}` : version;
}
