# runs - clone-server test run records

One job: store raw logs, runtime files, and triage status from real tests on the Skyblock clone server.

## Inputs
- Reference (every run): `../_templates/test-run/CONTEXT.md`

Do NOT load: old resolved runs unless checking for a regression; raw zips in `Example Attempts/`.

## Process
1. Copy `_templates/test-run/` to `runs/run-NNN-<slug>/` (never start from a blank file).
2. Drop the server/client log files and runtime files into that folder and fill in its `CONTEXT.md`.
3. Set `status:` in frontmatter (`captured -> triaged -> resolved`).
4. Rebuild the index from the workspace root: Run `python -I _tools/index.py runs`.

## Outputs
- `runs/run-NNN-<slug>/CONTEXT.md` plus dropped logs and runtime artifacts
- Generated index: `_index.md` (rebuilt by script, never hand-edited)

## Check
Run `python -I _tools/index.py runs` and `python -I _tools/links.py`; confirm the new run appears in `runs/_index.md` with its current `status`.
