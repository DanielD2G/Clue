# Clue — repository rules

## Language

**English only.** Everything written to this repository and to GitHub is in English: code, comments, log and UI source strings, docs, measurement reports, the site, commit messages, branch names, PR and issue titles and descriptions, and release notes. Translations of the app live only in `ClueClient/app/src/main/res/values-<lang>/`; the default `res/values/` is English. Conversation with the owner may be in Spanish, but nothing in Spanish gets committed or posted.

## More rules

The Android client's rules (performance, latency, measurement, upstream merges) are in [`ClueClient/AGENTS.md`](ClueClient/AGENTS.md).

## The nightjar-base branch

On the `nightjar-base` branch, `ClueClient/` is upstream [Nightjar](https://github.com/RamazanKara/nightjar), imported with `git subtree` and full history, plus Clue's rebrand. See [`docs/nightjar-base.md`](docs/nightjar-base.md).

- `ClueClient/AGENTS.md` there is upstream's file, kept unchanged for merges. Its Nightjar-only rules (keep the applicationId `com.butterpollo.client` and Nightjar's signing key, say "Nightjar" in user-facing text) do not apply to Clue; its engineering rules do.
- Clue's rules still apply: English only, performance and input latency first, measurement before any optimization (the rules of `ClueClient/AGENTS.md` on `main`).
- Keep Clue's changes in `ClueClient/app/clue.gradle`, `ClueClient/app/src/clue/` and new files, mark edits to upstream files with `CLUE:`, and keep them few, so merges from upstream stay easy.
- Do not change Nightjar's streaming engine or protocol (`ClueClient/protocol/`) without a measurement and a plan for upstream merges.
