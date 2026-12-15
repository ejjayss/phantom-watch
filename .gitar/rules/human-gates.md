---
title: "Human gates"
description: "Gate files always need the owner, never an automatic fix"
type: automation
when: "A pull request modifies checks/, .github/workflows/, backend/supabase/migrations/, config/, or any build.gradle.kts file"
actions: "Post a comment listing the gate files touched and do not push fixes to them"
---

# Human gates

these files are how quality gets enforced here, so editing them is never a routine CI fix:

- checks/
- .github/workflows/
- backend/supabase/migrations/ (existing files)
- config/
- build.gradle.kts files and gradle/libs.versions.toml

PR touches one of them: list touched files in a comment. suggest changes in comment if you have to, but do not commit anything to them. never weaken a threshold, baseline, cap, or check just to get green.
