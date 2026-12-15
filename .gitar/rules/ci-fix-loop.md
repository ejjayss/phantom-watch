---
title: "CI fix loop"
description: "Fix failing checks on the PR branch until green, escalate gate files"
type: automation
when: "CI checks fail on a pull request"
actions: "Diagnose the failure, push fix commits to the PR branch, and repeat until checks pass or a human decision is needed"
---

# CI fix loop

checks fail on a pull request, do this:

- read the failing logs first and find root cause before touching code
- push fix commits to PR branch only, never merge the PR
- keep going while failure is in code this PR touched, max 3 fix tries per failure. then stop and comment root cause and what you tried
- infra failures (dependency resolution, network, runner flakes) get one rerun. do not change code to make a flake pass

fixing by editing gates is out:

- checks/ thresholds, caps, or baselines, or duplication threshold
- .github/workflows/ steps, permissions, or triggers
- config/ detekt baseline or rules
- backend/supabase/migrations/ files that already exist
- version pins in gradle/libs.versions.toml changed to make a check pass

failure in those files: comment what fails and stop.

providers.js work: never edit app/src/main/assets/providers.js alone. edit matching file under providers-src/ (core.js, shared.js, tail.js, or legs/<leg>.js) and make same change in generated bundle by joining parts in order listed in scripts/build_providers.mjs, then commit both.
