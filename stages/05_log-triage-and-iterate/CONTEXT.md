# 05_log-triage-and-iterate - diagnose server logs and patch mod

One job: analyze logs and runtime files from a clone-server test run in `runs/`, produce a concrete root-cause triage report, and apply approved fixes to `mod/`.

## Inputs
- Working (this run): `../../runs/_index.md`
- Working (this run): `../04_integration-and-build/output/release-notes.md`
- Reference (every run): `../../_shared/toolchain.md`
- Reference (every run): `../../_shared/architecture.md`

Do NOT load: resolved prior runs unless checking for a regression; raw zips in `Example Attempts/`.

## Process
1. Read `../../runs/_index.md` to locate the latest `status: captured` run folder, then read only that run's `CONTEXT.md` and attached log/runtime files.
2. If no `captured` run exists, stop and ask the owner which run folder or log files to triage.
3. Identify each failure or mismatch (version/API error, GUI title/slot drift, parsing bug, math/config issue), map it to exact files in `mod/`, and write `output/triage.md` with proposed minimal fixes.
4. After owner approval of `output/triage.md`, patch `mod/`, rebuild the `.jar`, update the run's frontmatter `status:` (`triaged` -> `resolved`), and run `python -I _tools/index.py runs`.

## Outputs
- `triage.md` -> `output/` (root causes with exact log evidence and proposed patches)
- Updated code and rebuilt `.jar` -> `../../mod/`
- Updated run status -> `../../runs/_index.md`

## Check
The owner reviews `output/triage.md` before patches are applied (or before re-deploying the rebuilt `.jar` to the clone server).
