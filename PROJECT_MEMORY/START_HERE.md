# Audio-Go — Start Here

Updated: 2026-12-20
Repository: `Dreamboat-Q/AudioGo`
Main checkpoint: always resolve the live `main` SHA from GitHub; never rely on a stored SHA here.

## 本地路径（2026-12-19 变更，先看这个）
- 本机产物已从 Downloads 根目录迁到 `C:\Users\Administrator\Downloads\doubao\`：
  - 源码仓库：`C:\Users\Administrator\Downloads\doubao\AudioGo\audiogo-git`
  - 构建脚本与日志：`C:\Users\Administrator\Downloads\doubao\AudioGo\_tools`
- **安装包与 APK 不再在本地长期保留**：最新 v1.3.0 三个资产已在 GitHub Release（tag `v1.3.0`，id 489247540），
  需要时从 Release 下载；本地只留 `target\release\Audio-Go.exe` 用于开发调试。
- 旧的 `Downloads\audiogo-git`、`Downloads\_tools` 已不存在；各 bat/ps1 与 PROJECT_MEMORY 文档里的路径已批量替换。
- Android 只能在纯 ASCII 路径编译（NDK lld 不认中文路径），临时副本用完即删。
- 今后所有新生成文件一律写进 `doubao\<项目>\`，不要再写到 Downloads 根目录。
## 延迟标杆（2026-12-19 用户澄清，别再用 audio-share 当尺子）
- 用户明确：**audio-share 延迟并不低**；他体感最低的是本项目前身 Gemacast v1.0/v1.1 的那代，
  对应档位是「低延迟」= **固定 10 ms**。
- 1.2.0 早期（`9bea44a`）把最低档从 10 ms 改成 20 ms，净多 10 ms —— 这是"变差了"的唯一代码级原因
  （采集/发送/pacer/码率默认值都与 v1.1.0 同构）。
- 现在：`ultra` 10 ms（显式 opt-in）/ `wired` 20 ms / `fast` 20–40 / `balanced` 25–70 /
  `stable` 40–120 / `resilient` 60–220；`auto` 在验证过的干净 5 GHz 链路上可降到 `ultra`。
- 验收线：**不低于 v1.1.0 的 10 ms 体感**，且不吞字、不叠字、暂停后可被眼镜双击唤醒。

## Fast recovery
1. Read `PROJECT_MEMORY/LATEST_HANDOFF.md` for live state and the next executable action.
2. Read `PROJECT_MEMORY/WORKING_SET.md` for durable product constraints and the implemented capability map.
3. Read `PROJECT_MEMORY/BLOCKERS.md` before attempting any unresolved issue; do not repeat a recorded failed route.
4. Verify current GitHub main, PR heads, rules, CI, artifacts and Release state. Memory is a compact checkpoint, not live evidence.

## Do not read history by default
- Do not read `SESSION_LOG.md`, old `CURRENT_STATUS.md`, all of `TEST_RESULTS.md`, or the entire historical tail of `TASK_TRACKER.md` at startup.
- Search/fetch only the exact historical incident or evidence required.
- Read `DECISIONS.md` only when a durable decision is being changed or questioned.
- Read `docs/FIRST_RELEASE_ACCEPTANCE.md` only when preparing or recording physical acceptance.

## Mandatory ongoing upkeep
After every meaningful code change, experiment, decision, test milestone or merge:
1. Record the outcome, exact SHA and test result in the correct file while evidence is fresh.
2. Update the relevant blocker/trial immediately, including failed attempts and the next untried path.
3. Refresh `LATEST_HANDOFF.md` whenever live state or the next action changes.
4. Update `WORKING_SET.md` only when durable capabilities, constraints or decisions change.
5. Before handoff, independently audit commits/diffs, task state, PR dependencies, tests, risks and memory for omissions, duplication, contradictions and stale claims.

Keep each update concise. Do not duplicate large status blocks across files. Close resolved blockers and retain their durable conclusion in the task row or working set; keep detailed proof in `TEST_RESULTS.md` and concise chronology in `SESSION_LOG.md`.
