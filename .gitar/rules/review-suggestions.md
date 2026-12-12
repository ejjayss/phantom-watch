---
title: "Review suggestions only"
description: "Code review findings are suggestions, fixes only on explicit owner request"
type: automation
when: "On every pull request review"
actions: "Post findings as suggestions in one consolidated comment; do not auto-apply review fixes"
---

# Review suggestions only

- Code review findings are suggestions. Do not push fixes for review findings unless the owner explicitly asks for a fix in a PR comment.
- One consolidated summary per review. Inline comments only for issues that need a line anchor, never repeat the same finding per file.
- Do not comment on generated output: web/web/**, build outputs, lockfiles, or the generated providers.js bundle (comment on providers-src/ parts instead).
- CI failure fixes follow the CI fix loop rule, not this one.
