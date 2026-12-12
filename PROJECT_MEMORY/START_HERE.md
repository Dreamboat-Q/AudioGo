# Audio-Go — Start Here

Updated: 2026-12-12
Repository: `Dreamboat-Q/AudioGo`
Main checkpoint: always resolve the live `main` SHA from GitHub; never rely on a stored SHA here.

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
