---
title: "Review suggestions only"
description: "Code review findings are suggestions, fixes only on explicit owner request"
type: automation
when: "On every pull request review"
actions: "Post findings as suggestions in one consolidated comment; do not auto-apply review fixes"
---

# Review suggestions only

- code review findings are suggestions. do not push fixes for them unless there is a clear ask for a fix in a PR comment
- one summary comment per review. inline comments only when issue needs a line anchor, do not repeat same finding on every file
- do not comment on generated stuff: web/web/**, build output, lockfiles, generated providers.js bundle. comment on providers-src/ parts instead
- fixes for failing CI follow CI fix loop rule, not this one
