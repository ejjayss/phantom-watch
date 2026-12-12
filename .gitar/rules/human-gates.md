---
title: "Human gates"
description: "Gate files always need the owner, never an automatic fix"
type: automation
when: "A pull request modifies checks/, .github/workflows/, backend/supabase/migrations/, config/, or any build.gradle.kts file"
actions: "Post a comment listing the gate files touched and do not push fixes to them"
---

# Human gates

These files define how quality is enforced, so a fix that edits them is never a routine CI fix:

- checks/
- .github/workflows/
- backend/supabase/migrations/ (existing files)
- config/
- build.gradle.kts files and gradle/libs.versions.toml

When a PR touches them, list them in a comment for the owner. Suggest changes in comments if needed, but do not commit changes to them, and never weaken a threshold, baseline, cap, or check to reach green.
