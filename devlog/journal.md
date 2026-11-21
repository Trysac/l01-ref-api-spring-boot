# Journal

## 2026-11-20
- Session S001 started 23:00 (-05:00) on the R1 line after r1-aforo-spec v1.0.0. Created
  `Trysac/l01-ref-api-spring-boot` (private until §9, 11 topics). Toolchain without Docker:
  local JDK 25, cached Gradle 9.7.1, Spring Boot 4.2.0; spec pinned to v1.0.0 in `.aforo-spec/`.
- Part A (foundation, auth, orgs, members, venues, events) committed: 78 tests, 16/54 Hurl files green, the rest wait for part B. No Spring Security: three servlet filters give the contract precedence (405, 413, 401, 429). Filed 11 spec issues on r1-aforo-spec (Trysac/r1-aforo-spec#1..#11).
- Part B done: every conformance layer green (fast, 246/246), 105 own tests, 94.2 % line coverage, 500-thread race exact. First green `make ci` 1.6 min (351 tests). Filed spec issues #12-#18.
