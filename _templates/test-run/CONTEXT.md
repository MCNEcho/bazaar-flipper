---
title: "{run-id} - {short summary}"
description: "{one-line outcome of this clone-server test}"
status: captured
mod_version: "{x.y.z}"
mc_version: "26.3"
---

# {run-id} - clone-server test run

## Build tested
- Jar: `{filename.jar}`
- Stage / commit: `{stage or git hash}`

## Attached artifacts
Drop raw files beside this `CONTEXT.md` and list them here:
- Logs: `{latest.log / debug.log}`
- Runtime files: `{config json / dumps / screenshots}`

## What was tested
- {command, screen, or market scenario exercised on the clone server}

## Observed behavior
- Expected: {what should have happened}
- Actual: {what happened instead}

## Triage status
Update frontmatter `status:` as the run moves through `captured -> triaged -> resolved`, then run `python -I _tools/index.py runs`.
