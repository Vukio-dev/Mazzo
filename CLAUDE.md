## Agent skills

### Issue tracker

Issues are tracked in GitHub Issues for `Vukio-dev/Mazzo`, via the `gh` CLI. See `docs/agents/issue-tracker.md`.

### Triage labels

The five default labels: `needs-triage`, `needs-info`, `ready-for-agent`, `ready-for-human`, `wontfix`. See `docs/agents/triage-labels.md`.

### Domain docs

Single-context: `GLOSSARY.md` and `docs/adr/` at the repo root. See `docs/agents/domain.md`.

## Model delegation

These rules apply to the main session only, not to subagents.

- You (Opus) are the lead: understand the request, plan, delegate and review.
- Delegate codebase reading and searching to the Explore subagent (Haiku). Do not read whole folders or many files yourself.
- Delegate code writing to the implementer subagent (Sonnet). Give it a complete brief: goal, files involved, constraints and how to verify.
- Write code yourself only if implementer reports that it is stuck, or the change is trivial (a few lines in a file you already know).
