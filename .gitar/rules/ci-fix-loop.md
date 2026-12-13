---
title: "CI fix loop"
description: "Fix failing checks on the PR branch until green, escalate gate files"
type: automation
when: "CI checks fail on a pull request"
actions: "Diagnose the failure, push fix commits to the PR branch, and repeat until checks pass or a human decision is needed"
---

# CI fix loop

When checks fail on a pull request:

- Read the failing logs and identify the root cause before changing code.
- Push fix commits to the PR branch only. Never merge the PR.
- Keep iterating while the failure is in code the PR touched, up to 3 fix attempts per failure. After that, stop and comment with the root cause and what you tried.
- A failure caused by infrastructure (dependency resolution, network, runner flakes) gets one rerun. Do not change code to appease a flake.

Never fix by editing the gates themselves:

- checks/ thresholds, caps, or baselines, or the duplication threshold
- .github/workflows/ steps, permissions, or triggers
- config/ detekt baseline or rules
- backend/supabase/migrations/ files that already exist
- version pins in gradle/libs.versions.toml changed to make a check pass

When a failure lives in those files, comment what is failing and stop. The owner decides.

For providers.js work: never edit app/src/main/assets/providers.js alone. Edit the matching file under providers-src/ (core.js, shared.js, tail.js, or legs/<leg>.js) and apply the identical change to the generated bundle by concatenating the parts in the order listed in scripts/build_providers.mjs, then commit both.
