# Plan: update-optimize — dependency refresh + hot-path optimization

## Goal

Bring the stack current and remove measurable waste, in small independently
shippable phases (one PR per phase, repo green after each). No feature work.
Phases are ordered by risk/value: fix the safety net first, then upgrade, then
optimize with measurements.

## Baseline (2026-11-28, develop @ de45896)

- Frontend: `npm run lint` 0 errors / 15 warnings (10× `react(set-state-in-effect)`,
  4× `only-export-components`, 1× `purity`); `npm test` 67 files / 389 tests green.
- Backend: `mvn clean install -pl backend -am` BUILD SUCCESS — 806 tests, 0 failures, 2 skipped (gated ITs off), 1:09 min.
- Updates available: Spring Boot 4.1.1 → 4.2.0, springdoc 3.1.0 → 3.2.1; frontend
  minors (react 19.3, vite 8.4, react-query 5.108, oxlint 1.95, playwright 1.65, …)
  and majors (typescript 7, vitest 5, jsdom 31, jest-dom 8).

## Findings (evidence)

| # | Finding | Evidence | Severity |
|---|---|---|---|
| F1 | CI integration job runs a deleted test and skips 3 gated ITs | `ci.yml` `-Dtest=…,AppBuilderIT,…` (removed in 111111f); `CustomAppIT`, `SavedViewIT`, `PlatformSwitchImpersonationIT` never run in CI; `failIfNoSpecifiedTests=false` hides it | **High** (tenant-isolation/JSONB safety net silently off) |
| F2 | Docker build Maven ≠ wrapper Maven | `Dockerfile` `maven:3.9.6` vs `.mvn/wrapper` 3.9.16 | Low |
| F3 | RISK-34 open: SB4 deprecated starters | `spring-boot-starter-web`, `…-oauth2-resource-server`, `HttpMessageConverters` | Medium (breaks on a future SB) |
| F4 | Tenant resolution = 1 public-schema query per request | `TenantFilter.resolveBySubdomain` → `findBySubdomain` every request, no cache | Medium (perf) |
| F5 | Request log = synchronous INSERT on every tenant request (incl. GET) | `RequestLogFilter` finally → `RequestLogService.record` (REQUIRES_NEW) | Medium (perf, latency) |
| F6 | `t_request_logs` grows unbounded, 5 indexes | `TokenPurgeJob` purges tokens only; tenant `V2__request_logs.sql` | Medium (storage + write amplification) |
| F7 | Startup work is O(tenants) × 3 sequential passes | `TenantMigrationRunner`, `ModuleSyncRunner`, `RbacSeeder` each loop all tenants | Low now, grows with tenants |
| F8 | Frontend lint warnings (cascading renders) | `NoteEditorPage.tsx:65,75` + 8 more `set-state-in-effect` | Low |
| F10 | Full-reactor jar embedded the PREVIOUS build's SPA; stale chunks accumulated | reactor order backend→frontend; frontend copies `dist/` into `backend/src/main/resources/static` after backend is packaged and never cleans it (34 MB) — E2E `module-crud` hit the pre-K-58 modal UI. Docker image unaffected (copies dist itself) | **High** (E2E/jar tested stale UI) — fixed in Phase 2 |
| F9 | Large modules | `UserService` 657 lines; `DataTable.tsx` 1324; `messages.ts` 1762 | Low (maintainability) |

Per-request DB cost today (authenticated tenant GET): company lookup (public) +
`tokenInvalidBefore` lookup + Redis blacklist check + business queries + request-log
INSERT. `tokenInvalidBefore` stays uncached on purpose (RISK-21 revoke must be immediate).

## Phases / steps

### Phase 1 — Safety net (CI + Docker) — tiny, do first
- [x] Run all gated ITs locally (Docker) to learn whether the 3 un-run ITs still pass: `./mvnw -pl backend -am test -Dtest='*IT,CrossTenantIsolationTest' -Dforgesys.pg.it=true -Dforgesys.redis.it=true -Dsurefire.failIfNoSpecifiedTests=false` — 6 classes / 20 tests green (OrbStack needs `DOCKER_HOST` + `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE`, documented in README)
- [x] Fix any rot found — none; stale `AppBuilderIT` refs fixed (`CustomAppRecordSearchExecutor` javadoc, DECISIONS RISK-20)
- [x] `ci.yml` integration job: select by pattern (`*IT,CrossTenantIsolationTest`) so new ITs cannot be forgotten; README carries the same command
- [x] `Dockerfile`: builder = `eclipse-temurin:21-jdk-alpine` + `./mvnw` (Maven 3.9.16 from wrapper); also `COPY infra/templates` — image jar previously lacked the K-51 classpath mail-template fallback (prod compose masked it via volume mount)
- Verify: `docker build .` ✓, `unzip -l application.jar | grep mail/` lists 6 templates ✓; `mvn clean install -pl backend -am` ✓; CI run pending (after push)

### Phase 2 — Patch/minor dependency refresh (no majors)
- [x] Frontend minors/patches in `package.json` (react/react-dom 19.3.1, react-query 5.108.4, react-router-dom 7.18.7, vite 8.4.0, @vitejs/plugin-react 6.3.0, tailwind 4.3.5, oxlint 1.95.0, playwright 1.65.1, zustand 5.1.0, react-toastify 11.2.0, testing-library patches, @types/react 19.3.3 / react-dom 19.3.0) + in-major patches vitest 4.1.12, jsdom 30.1.3, @types/node 24.19.4 (stays on Node 24 line)
- [x] `npm audit`: 3 → 0 (vitest/mocker GHSA via vitest 4.1.12; undici high via jsdom 30.1.3 → undici 8.14)
- [x] New oxlint findings: no errors; +1 `set-state-in-effect` warning (16 total) — folded into Phase 7, not fixed here
- [x] vite 8.4 merges the shared vendor chunk (`Field-*`) into `index` (483 kB): bisected — NOT a regression, 8.2 modulepreloaded + statically imported it (same initial bytes, one fewer request)
- [x] F10 fix: root `<modules>` frontend before backend; frontend `maven-clean-plugin` also cleans `backend/src/main/resources/static`
- Verify: lint 0 errors ✓; `npm test` 389/389 ✓; `npm run build` ✓; `npm run e2e` 5/5 ✓ (was 4/5 on stale SPA); `mvn clean install` ✓ (806 tests); jar 91 → 82 MB, static 34 MB → 1.2 MB

### Phase 2.5 — UI: performance + design fixes (inserted by user request, before Phase 3)

Evidence: prod-like jar + Playwright audit (scratchpad script; 14 routes × desktop 1440 / mobile 390, screenshots + network). Healthy: lazy route chunks 3–18 kB, 1 API call per list page, no horizontal page scroll on mobile.

**2.5a — Performance (objective, measured)** — DONE locally 2026-11-28
- [x] Hashed `/assets/**` → `max-age=31536000, public, immutable` (own resource handler in `WebMvcConfig`; missing chunk = 404, not index.html); shell/client routes → `no-cache` (explicit header makes Spring Security skip its `no-store`). SecurityConfig untouched
- [x] `server.compression` for html/css/js/svg only — JSON API deliberately uncompressed (no BREACH surface). Main JS on the wire 483 → 139 kB
- [x] RequestLogFilter: non-`/api/` paths skipped (body context still cleared first) — `RequestLogFilterChainTest.skipsWriteForSpaRequestsOnTenantHost`
- [x] Session bootstrap surface-scoped (`app/bootstrapSessions.ts` + test): cold `/login` 4 → 2 API calls
- [x] `/custom-apps` usage probe only while a search/filter is active (list total is the usage otherwise): 3 → 2 API calls
- [x] Phase 7 partially folded: 5 safe `set-state-in-effect` sites fixed (AppShell drawer, RecordsPanel view switch, NoteEditor default project, useClientPagination clamp → render-time adjust/derive). Kept on purpose: async form seeding (AssignSection, NoteEditor seed, ColumnFilterButton — needs component split), DataTable timer/scroll/ref effects, dev-only QueryInspector. Lint warnings 16 → 12
- Verify: cold login JS 471 → 138 kB, CSS 69 → 12 kB; request-logs show only `/api`; `SpaFallbackTest` +3; backend 810 ✓; frontend 399 ✓; e2e 5/5 ✓

**2.5b — Design fixes within the K-54 contract (no new visual language)** — DONE locally 2026-11-28
- [x] Fonts self-hosted: Inter + Outfit variable woff2 (latin + latin-ext for Turkish) in `src/assets/fonts/` (hashed → immutable cache), OFL texts alongside, latin subsets preloaded; Google Fonts links removed. `--font-sans` aligned to the documented contract (Inter body; Outfit-first token predated K-54)
- [x] Login + platform login: `AuthCard` glassmorphism (`bg-sidebar/90 backdrop-blur-md shadow-2xl shadow-black/50` — banned list) → card recipe `bg-surface border-glass shadow-sm`; inputs lacked a border color (`INPUT_BASE` is color-less by design) → `border-glass`. ProfilePage card: dropped no-op `backdrop-blur-md`
- [x] `SelectInput` md control `text-sm` (inherited 16px before)
- [x] Count units: `common.unit.{role,group}.{one,other}` — EN "1 role", TR "3 rol" (Turkish keeps singular; was "3 roller")
- [x] Request Logs user cell: email truncated + title, UUID removed (detail drawer keeps it copyable)
- [x] SearchInput `sm:w-80` + 3 over-long placeholders shortened
- [x] Password hint no longer duplicated as placeholder (UserDetailPage, ResetPasswordModal); "Rows per page" label visible next to size segments
- [x] `frontend/AGENTS.md`: self-hosted fonts + `INPUT_BASE` border-color gotchas
- Verify: screenshots (login/users/new user) ✓; no CSP font errors; `npm test` 400 ✓; lint 0 errors; e2e 5/5 ✓

**2.5c — Bigger visual changes (only if user opts in; each needs a K-54 amend)**
- [x] Mobile: uncontrolled DataTable below `md` renders the auto-card layout (`lib/useMediaQuery`); card mode gained a sort/filter control strip (header controls had no home without `<thead>`) + `onRowClick` (click/Enter). Opt-out = `viewModes` without `'card'`. No production page uses bulk selection, so nothing is lost. Verify: mobile screenshots ✓ (no h-scroll), DataTable +3 tests, `npm test` 403 ✓, e2e 5/5 ✓
- [x] Dark theme (user approved preview 2026-11-28, `system` default): token-only (`index.css` prefers-color-scheme block + `[data-theme=dark]`), `store/themeStore` + `ThemeToggle` in both shell footers, applied before first render in `main.tsx`; on-accent text `text-surface` → `text-white` (Button, SavedViewsMenu, ErrorBoundary, QueryInspector). Verify: OS-dark screenshots (no attribute) ✓, `themeStore.test` +3, `npm test` 406 ✓, e2e 5/5 ✓
- [x] Home page: user chose to keep Projects (no dashboard / stat banners)
- [x] Graduated: DECISIONS K-54 amend 2 + K-19 amend; `frontend/AGENTS.md` dark-theme + on-accent rules

### Phase 3 — Spring Boot 4.1.1 → 4.2.0
- [ ] Bump `spring-boot.version`, `springdoc.version` (3.2.x), `hibernate-jpamodelgen.version` = BOM's `hibernate.version`
- [ ] Read SB 4.2 release notes / deprecations; fix compile + test breakage
- Verify: `mvn clean install`; gated ITs; `npm run e2e` (prod-like jar)

### Phase 4 — RISK-34: SB4 starter renames (closes RISK-34)
- [ ] `spring-boot-starter-web` → `spring-boot-starter-webmvc`; `…-oauth2-resource-server` → `spring-boot-starter-security-oauth2-resource-server`
- [ ] Replace deprecated `HttpMessageConverters` usage
- [ ] DECISIONS.md RISK-34 → ÇÖZÜLDÜ
- Verify: `mvn clean install` with no deprecation warnings for these starters; e2e

### Phase 5 — Request-log cost (F5 + F6) — needs decision D1
- [ ] Add `t_request_logs` retention purge to the scheduled job (config `forgesys.audit.request-log-retention-days`, default per D1)
- [ ] Apply D1 write-path choice (see Decisions pending)
- [ ] Re-check indexes vs. actual query surface (request-logs list filters) — drop unused ones only via a new tenant migration (ask first, RISK-16)
- Verify: purge test (H2) + `RequestLogFilterChainTest` still green

### Phase 6 — Tenant resolution cache (F4) — needs decision D2
- [ ] Measure first: statement count for a typical tenant GET (Hibernate statistics in a test)
- [ ] In-process subdomain→schema cache with short TTL; evict on company status/subdomain change (`PlatformCompanyService` status transitions)
- [ ] Test: SUSPENDED company stops resolving immediately on the same instance; TTL bound documented for multi-instance
- Verify: statement count drops by 1/request; tenant-isolation tests green

### Phase 7 — Frontend hygiene (F8)
- [ ] Remove the 10 `set-state-in-effect` patterns (derive during render / key-reset); keep behavior covered by existing tests
- [ ] Measure bundle (`vite build` report); only split chunks / i18n if a chunk is clearly oversized
- Verify: lint warnings ≤ 5; `npm test`; e2e

### Phase 8 — Majors & platform (each its own decision, NOT committed to)
- [ ] TypeScript 7 (native compiler) — spike branch, measure `tsc -b` time
- [ ] Vitest 5 + jsdom 31 + jest-dom 8 together
- [ ] Java 21 → 25 LTS (+ evaluate virtual threads: TenantContext is ThreadLocal; pinning fixed in JDK 24+)
- [ ] Startup O(tenants) passes (F7) — only when tenant count makes it visible
- [ ] Large-file splits (F9) — only alongside feature work touching those files

## Decisions pending (user)

- **D1 — request-log write path:** (a) keep sync, add retention only; (b) log only mutating methods + errors (GET 2xx skipped); (c) async batch writer (first `@Async` consumer → requires TaskDecorator, RISK-10). Recommendation: (a)+(b) first, (c) only if latency shows up.
- **D2 — tenant cache staleness:** acceptable TTL for a suspended tenant on *other* instances (e.g. 30 s), or skip the cache. Today prod is a single container, so same-instance eviction covers it.

- **D3 — UI scope: DECIDED 2026-11-28** — all of 2.5a + 2.5b + 2.5c, constraint: **minimal design, no "AI-template" fixtures** (stat banners, decorative icon rows, gradients — K-54 banned list stays binding). Order: 2.5a → 2.5b → mobile card view → bigger refresh (dashboard/dark mode) as a preview/proposal FIRST, implemented only after user approval.

## Claims

| Phase | Agent/owner | Status |
|---|---|---|
| — | — | — |

## Status log

- 2026-11-28 — Plan created from analysis; no code changed.
- 2026-11-28 — Phase 1 landed locally (uncommitted): CI IT pattern, Dockerfile wrapper + mail templates. All gated ITs green on real PG/Redis.
- 2026-11-28 — Phase 2 landed locally (uncommitted): frontend minor/patch refresh, audit clean. Found + fixed F10 (reactor order shipped stale SPA in jar). Root pom edited (chokepoint, solo session).
- 2026-11-28 — Phase 2.5 inserted (user: UI design + perf before Phase 3; D3 decided). 2.5a landed locally (uncommitted).
- 2026-11-28 — 2.5b landed locally (uncommitted). Mobile card view landed. Dark theme approved + landed; Phase 2.5 COMPLETE (uncommitted). Graduated: K-54 amend (+ mobile auto-card) (self-hosted fonts, Inter body), K-19 amend (request log = `/api/**` only).
