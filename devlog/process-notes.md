### What worked

- **A frozen, executable spec.** With the conformance suite and the reference oracle already
  green, the pilot had an objective target from minute one: part A ended at 16/54 Hurl files,
  part B at 54/54 and every layer green, with no debate about what "done" means.
- **Two sequential parts by one writer.** Foundation, auth and the resource CRUD first, then
  bookings and webhooks on top of the same schema and extension points; the second part reused
  the first part's context instead of rediscovering it.
- **Reviews before the release.** Three reviewers found the defects tests could not: a key
  stuck for 24 h after a crash, duplicate sends with two instances, a slow receiver stalling
  the dispatcher, a random key silently breaking stored secrets after a restart.
- **The pilot fed the spec.** 18 issues on `r1-aforo-spec`, each with the reading chosen.

### What we would improve

- **Branch per block.** This repo committed straight to `main` with local gates; the protocol
  asks for short `feat/*` branches merged with `--no-ff`. Next pieces start on a branch.
- **Observe RED for every fix.** Most review fixes were written before their tests.
- **Measure tokens per piece.** The orchestrator session spans r1-aforo-spec and L01, so the
  cost split between them is an estimate (see the session line).
- **The PostgreSQL path is unverified** until Docker is authorized; H2 hides the differences
  that matter most for the locking strategy.
