# 2026-12-10 RuntimeVulkan Plan Ledger

## Preflight rulings

- Ruling: Keep implementation in `D:\RuntimeVulkan` and treat this fresh repository as the isolated workspace — the user explicitly chose this project directory; creating a sibling worktree would make the requested project less directly reviewable — cost if wrong: less branch isolation, though the project contains only this work.
- Ruling: Treat Vulkan 1.0 as the required baseline and 1.1–1.4 as negotiated optional API levels, capped at 1.4 — this preserves operation on 1.0-only drivers while meeting the requested version range — cost if wrong: the user may have meant separate testing on each API revision, which requires additional hardware or driver environments.
- Ruling: Ship an empty workspace with no bundled demo scene/assets — the user explicitly rejected demos and requested a product for individual and enterprise use — cost if wrong: newcomers have less immediately visible example content, intentionally accepted.
- Ruling: Frame enterprise scope as maintainability, explicit boundaries, serialization, diagnostics, and reproducible verification; do not imply enterprise deployment/compliance features not implemented — this is honest scope control — cost if wrong: enterprise users may expect more management/integration features in this first milestone.

## Task records

- Task 1: pending.
- Task 2: pending.
- Task 3: pending.
