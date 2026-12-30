# 02_market-and-engine - build Bazaar fetcher and flip engine

One job: implement normalized Bazaar market ingestion and the pure flip-scoring/filtering engine in `mod/`.

## Inputs
- Working (this run): `../01_spec-and-scaffold/output/spec.md`
- Working (this run): `../../mod/README.md`
- Reference (every run): `../../_shared/toolchain.md`
- Reference (every run): `../../_shared/architecture.md`

Do NOT load: `Example Attempts/` zips, `runs/`, or Stage 03+ contracts.

## Process
1. If `../01_spec-and-scaffold/output/spec.md` is missing or empty, stop and say so.
2. Implement `config/` persistence and `market/` data models plus non-blocking fetcher/parser matching the data source locked in `spec.md`.
3. Implement `engine/` flip-scoring logic (buy/sell spread, configurable tax deduction, net profit, margin %, volume/fill-rate scoring, anomaly/manipulation filters, and ranked top-N output).
4. Document the exact formulas, default filter thresholds, and data schemas in `output/engine-design.md`.
5. Run `gradlew.bat build` inside `mod/` to verify clean compilation (minimal local testing only).

## Outputs
- `engine-design.md` -> `output/` (formulas, config keys, default thresholds, and edge-case rules)
- `config/`, `market/`, and `engine/` packages -> `../../mod/`

## Check
The owner reviews `output/engine-design.md` to verify the spread/tax/volume formulas and config defaults match the clone server's Bazaar economy before Stage 03 starts.
