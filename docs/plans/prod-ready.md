# Plan: prod-ready — one-command prod stack, docs cleanup, deferred items

## Goal

`docker compose up -d` (K-66: the one `docker-compose.yml`) brings up the WHOLE system (TLS gateway,
app, PostgreSQL, Redis) on a fresh host with every operator input in ONE commented config
file — no separate DevOps install guide. Then tidy `docs/`, then work the deferred items
one at a time.

## Findings (2026-11-28, develop @ e6ba9a9)

| # | Finding | Evidence |
|---|---|---|
| P1 | Prod stack cannot start: no RSA key source | `RsaKeys` fail-fast in prod (RISK-23); `.env.example` + compose carry no `jwt.rsa.*` |
| P2 | No platform admin in prod | `PlatformAdminBootstrapProperties.enabled` defaults false; no `FORGESYS_BOOTSTRAP_PLATFORM_ADMIN_*` in env/compose |
| P3 | Wrong links / tenant resolution in prod | `BASE_DOMAIN`, `APP_BASE_URL` commented out → `localhost` / `http://localhost:3000` |
| P4 | No TLS, yet cookies are `Secure` | app publishes plain `8080`; `infra/ssl` mounted but unused; K-33 deferred |
| P5 | Same DB credentials entered twice | `POSTGRES_*` vs `SPRING_DATASOURCE_*` must match by hand |
| P6 | Compose re-adds the removed dialect | `SPRING_JPA_DATABASE_PLATFORM=…PostgreSQLDialect` (HHH90000025, removed in update-optimize) |
| P7 | Server builds from source | `app.build:` while CI already publishes `ghcr.io/…:{edge,latest,sha-*}` |
| P8 | Client IP spoofable (security) | `RequestMetadataFilter` trusts the first `X-Forwarded-For` token unconditionally while compose publishes the app directly → fake IP per request bypasses the IP rate limit + forges audit IPs. Fix: only the gateway is published (Traefik replaces untrusted `X-Forwarded-*`), Tomcat `server.request.header.forwarded.strategy=web-server` (also makes `isSecure()` true → HSTS actually sent) |
| P9 | Bare-domain login broken in prod (found by the HTTPS prod-stack e2e) | verify page "Sign in as admin" + bare `/login` send the tenant as `X-Tenant-ID`, which `TenantFilter` honours in **dev only** → admin of a freshly verified company cannot sign in; dev e2e can't see it. Also `tenantStore` treats the first label of any 3+-label host as a tenant → `BASE_DOMAIN=app.example.com` is misread as tenant `app` |
| D1 | `frontend/README.md` = untouched Vite template | file head |
| D2 | Stale refs | notes/backend-security-config (`SystemAdminBootstrap`, K-24 removed), ARCHITECTURE (`t_refresh_tokens`, `V4__`), README (`V1.1`) |
| D3 | README duplicates reference docs | 64-line endpoint list (= `docs/reference/endpoints.md`), 37-line directory tree (derive-from-code rule) |

## Phases

### Phase A — Gateway decision — DONE 2026-11-28
- [x] K-62 recorded (Traefik in compose, Cloudflare DNS-01, file provider, app behind gateway only, forwarded-header strategy); K-18 → superseded, K-33 → İPTAL

### Phase B — Single-config prod stack — DONE 2026-11-29
- [x] `secrets-init` one-shot: generates RSA key pair, password pepper, DB password into a named volume on FIRST run only (never overwrites) — operator never handles them
- [x] App reads generated secrets via Spring `configtree` (file name = property name); Postgres via `POSTGRES_PASSWORD_FILE` — P1, P5
- [x] `.env.example` → the only operator doc: required vars fail fast via `${VAR:?message}` (domain, ACME email, DNS token, SMTP, platform admin email) — P2, P3
- [x] Gateway service (per K-62): HTTPS + HTTP→HTTPS redirect + wildcard cert for `*.BASE_DOMAIN` — P4
- [x] App: not published (gateway only, P8) + forwarded-header strategy; drop the dialect env — P6
- [x] P9: public `GET /api/v1/auth/company/public-config` → `{baseDomain}`; login on a non-tenant host redirects to `https://<tenant>.<baseDomain>/login?email=`; verify page links straight to the tenant login; host→tenant detection uses `baseDomain`
- [x] CI `compose` job: render with the REQUIRED block only + `secrets-init` idempotency (path filter now covers `.env.example`, `infra/gateway/`, `infra/secrets-init/`)
- Verify ✓: isolated copy, one `up -d --build` → 6 services healthy; HTTPS e2e 5/5; no secret in logs; persistent JWT keys; 301→https; HSTS; 8080 closed; spoofed XFF ignored; redeploy kept secrets; `mvn clean install` 821 ✓; dev e2e 5/5 ✓. Real Let's Encrypt needs the real domain + token (first deploy: staging CA)

### Phase C — Docs cleanup (D1–D3) — DONE 2026-11-29
- [x] `frontend/README.md` → 5-line pointer; stale refs removed (D2: notes `SystemAdminBootstrap`/`UserDirectoryView`/`VerificationSender`, ARCHITECTURE `t_refresh_tokens`/`V4__`/Nginx/PG16, README `V1.1`)
- [x] README 419 → ~120 lines: endpoint list + directory tree + generic Maven tutorial + false "mock fallback" claims removed; Production = `.env.example` + one command
- [x] ARCHITECTURE 387 → 321: prod topology (Traefik/secrets-init), single-tenant schema diagram, migration table → pointer, config section trimmed to facts; ROADMAP rewritten (remaining work only); MAIL_RUNBOOK prod section; infra/README rewritten; `infra/ssl` removed; DECISIONS: superseded entries (K-18/20/24/33) → one-liners, research/implementation logs + test-count Durum logs removed, dead plan link removed (74 IDs kept)
- [x] `docs/plans/update-optimize.md` deleted

### Phase D — Deferred items, one at a time (each its own step + user OK)
- [x] Architecture records (2026-11-29): RISK-37 (startup tenant passes — measured 104 tenants → 4.9 s startup, ≈10 ms/schema idle; triggers for a one-shot `migrate` service; follow-up drift metric → ROADMAP), K-36 amend + frozen #15 (committed migrations immutable from the first prod deploy), RISK-38 (session-level `search_path` → only session-mode poolers). persistence/AGENTS carries both rules
- [x] Request-log indexes (user chose option A, 2026-11-29): tenant `V7__drop_unused_request_log_indexes` drops `path` (filter is lower()+CONTAINS → B-tree unusable) and `status` (low cardinality); entity `@Index` list aligned; persistence/AGENTS next tenant = V8. Verify: dev DB 106 tenant schemas → all at V7, 0 dropped indexes left, 318 kept; gated ITs 20/20 (fresh tenants v7); backend 821 ✓. Side finding → RISK-37 (traffic served while startup migrations run)
- [x] RISK-37 follow-up (user chose, 2026-11-29): `tenant/TenantStartupStatus` + per-step gauge `forgesys.tenants.startup.failed` + one-line summaries in all 3 runners; readiness gate (prod readiness group `readinessState,db,redis`; compose + Dockerfile healthcheck + Traefik health check on `/actuator/health/readiness`). Verify: `StartupReadinessTest`, runner tests assert recorded failures, `TenantStartupFailureMetricTest`, backend 823 ✓; prod stack: gateway 502→503→200 during app start, metric exported, HTTPS e2e 5/5
- [x] TypeScript 7 / Java 25 — user decision 2026-11-29: postponed far out (ROADMAP "bilinçli ertelenen")
- [x] Conditional items (user: "do all non-urgent work", 2026-11-30): 7 `set-state-in-effect` warnings → 0 (state adjusted during render / `useSyncExternalStore`); `DataTable.tsx` 1364 → 773 lines (internals in `components/ui/dataTable/`, public imports unchanged); `UserService` 658 → 491 lines (`UserEmailFlowService`: email verification + self-service password reset). Verify: lint 0 warnings, vitest 444/444, `./mvnw clean install` 865 tests 0 failures

### Phase E — Loose ends (user: "solve all four, best practice", 2026-11-29)
- [x] E1 `RbacSeeder` hand-rolled `TenantContext` set/clear → `TenantContextExecutor` (backend/AGENTS rule; `clear()` dropped the previous context instead of restoring it)
- [x] E2 Prometheus + Alertmanager in the prod stack: scrape app:8081, rules (app down, tenant startup failures, 5xx rate), e-mail via existing SMTP to ALERT_EMAIL; internal-only (127.0.0.1 ports for SSH tunnels); promtool/amtool checks in CI; e2e proof: broken tenant → alert mail
- [x] E3 Let's Encrypt/Cloudflare: real issuance needs the real domain + token (deploy). Close the likely failure mode now: Cloudflare token/zone preflight before the gateway starts (fails `up` with a clear message); staging-first guidance
- [x] E4 `CustomAppRecordSearchExecutor` unchecked compiler warning

- Phase E results: E1 also covered `TenantProvisioningService` (2 sites) + `SourceRulesTest` fitness rule (negative-controlled); gated ITs 20/20. E4 also removed Jackson 3 `isTextual()` deprecations (8 sites) → compiler fully clean. E3 preflight tested against the real Cloudflare API (invalid token → clear stop; localhost → skip). E2 proven end to end: broken tenant → `[FIRING:1] ForgeSysTenantStartupFailed` mail in 73 s; alert rules unit-tested (incl. negative control). **Side finding RISK-39** (security): Turkish-locale `toLowerCase()` let `AUTHORIZATION` escape body masking — fixed (Locale.ROOT ×4) + build rule + tr-TR regression tests. Backend 827 ✓, e2e 5/5 ✓.

## Decisions (user, 2026-11-28)
- **G1 — gateway: Traefik** (in compose; supersedes the K-18/K-33 Nginx plan)
- **G2 — DNS: Cloudflare** — wildcard `*.BASE_DOMAIN` via ACME DNS-01 (`CF_DNS_API_TOKEN`)
- **G3 — image: build on server** (keep `build:`; P7 dropped)

## Claims
| Phase | Owner | Status |
|---|---|---|
| — | — | — |

## Status log
- 2026-11-28 — Plan created from analysis; no code changed.
- 2026-11-28 — G1–G3 decided (Traefik / Cloudflare / build on server). Phase A done (K-62). Security finding P8 (XFF spoofing) folded into Phase B.
- 2026-11-28 — Phase B: secrets-init, configtree, gateway, single .env done; prod stack verified locally over HTTPS (no secret in logs, persistent JWT keys, admin bootstrap, 301→https, HSTS sent, 8080 closed). e2e 4/5: signup exposed P9 (prod-only login bug) — fixing next.
- 2026-11-28 — P9 fix implemented: public-config endpoint (+AuthCompanyControllerTest), lib/tenantHost, LoginPage redirect to tenant subdomain, VerifyTenantPage direct tenant link, tenantStore 3-label heuristic removed. Frontend 418/418. NEXT: rebuild the scratch prod stack copy, re-run the HTTPS e2e (expect 5/5), then full `mvn clean install`; then Phase C (docs) and D (deferred). Uncommitted. Session stopped at usage limit.
- 2026-11-29 — Phase B DONE (P9 verified on the HTTPS prod stack, 5/5). K-62 → UYGULANDI. Next: Phase C (docs).
- 2026-11-29 — Phase C DONE: docs cleaned; link/anchor check over all tracked .md = 0 broken. Next: Phase D (deferred items, one at a time with user OK). Note: ROADMAP links this plan — repoint when the plan is deleted.
- 2026-11-29 — Phase D item 1 (architecture records) done; docs only.
- 2026-11-29 — Phase D item 2 (request-log indexes, V7) done. Measurement exposed RISK-37 nuance: runners run after Tomcat starts accepting traffic. Next: RISK-37 follow-up (user chose: tenant schema drift indicator).
- 2026-11-29 — Phase D item 3 (RISK-37 visibility + readiness traffic gate) done. Remaining Phase D: TS 7 / Java 25 (re-ask), conditional items.
- 2026-11-29 — TS 7 / Java 25 postponed by user. Only conditional items remain → epic ready to close.
- 2026-11-29 — Phase E DONE (E1–E4 + RISK-39). K-63 recorded. Epic ready to close.
- 2026-11-29 — Local prod mode added (K-62 amend): `docker compose --env-file local-prod.env up -d --build` = same stack on https://localhost, state in `infra/local/`; E2E 5/5 against it. **Deploy session (user's already-running VPS):** run local prod mode first; on the VPS check 80/443 are free (`sudo ss -ltnp`) — another web server there must be stopped or put behind/beside Traefik; then `.env` with `ACME_CA_SERVER` staging → real cert → delete this plan, repoint ROADMAP.
- 2026-11-29 — Found during local prod check: unknown/inactive subdomain answered `400 tenant_not_found` (tenant enumeration, raw JSON on `/login`). Fixed as K-64 — answers like a tenant without that user (login → `401 auth_bad_credentials`), per-subdomain rate-limit bucket; `UnknownTenantNoEnumerationTest`, full build + E2E 5/5 green. Operator signal added: WARN log + `forgesys_tenant_unresolved_requests_total` + alert `ForgeSysTenantProbeSpike` (promtool-tested).
- 2026-11-29 — Mail moved to the user's own Stalwart (K-62 amend 2): port 465 implicit TLS via new `MAIL_SMTP_SSL` (app + Alertmanager); local prod mode sends real mail (Mailpit overlay removed, settings in gitignored `infra/local/mail.env`). Verified live: signup verify mail + Alertmanager test alert delivered. **Deploy session:** add the MAIL_* / ALERT_EMAIL lines to the VPS `.env`; DKIM record not found under common selectors (DMARC `p=none`) — user to check Stalwart DKIM before real users.
- 2026-11-29 — K-65: one `.env` per machine. `local-prod.env` + `infra/local/mail.env` removed; local prod mode = `docker compose -f docker-compose-prod.yml up -d --build --wait` with the developer machine's `.env` (LOCAL PROD block in `.env.example`). `STATE_DIR` now required, project names pinned (`forgesys` / `forgesys-prod`), dev compose no longer interpolates `.env`. **Deploy session:** server `.env` needs `STATE_DIR=./infra`.
- 2026-11-29 — K-65 refined (user: no difference between local prod and prod): `STATE_DIR` and `infra/local/` removed — both use `./infra`; dev Postgres moved to Docker volume `forgesys_postgres-data`, dev logs console-only. Server `.env` needs no `STATE_DIR`.
- 2026-11-29 — K-66: one `docker-compose.yml` for every machine (prod compose renamed, dev compose deleted, project `forgesys`, Mailpit `profiles: [dev]`, db/redis on 127.0.0.1), dev profile on the stack's `infra/secrets/`, `DEV_API_TARGET` Vite proxy, `APP_JAVA_OPTS` remote debug, `infra/tools/live-backend.sh`. **Deploy session:** server commands lose `-f docker-compose-prod.yml`; verify `DEV_API_TARGET=https://<domain>` login from a laptop and `live-backend.sh` (LIVE_SSH user in the docker group) against the server.
- 2026-11-30 — K-68 (init steps as `init-<name>` + `infra/init/<name>.sh`). **Deploy session — the user's VPS already runs its own Traefik managing `*.aydn.dev`:** use TLS option B (README "Kendi Traefik'inle"): `.env` without `COMPOSE_PROFILES=gateway` / `CLOUDFLARE_DNS_API_TOKEN` (no gateway, no preflight), `BASE_DOMAIN=forgesys.aydn.dev`, `TRAEFIK_CERTRESOLVER` (+ `TRAEFIK_ENTRYPOINT` if not `websecure`); DNS `forgesys.aydn.dev` + `*.forgesys.aydn.dev` (the `*.aydn.dev` record/cert does not cover tenant hosts); that Traefik joins `forgesys_forgesys-net`; check `https://admin.forgesys.aydn.dev/login`. Also: `mail.aydn.dev` resolves to a Tailscale address — the VPS must reach it; once per machine `docker rm forgesys-data-init forgesys-secrets-init`; back up `infra/secrets/` + `infra/data/` together. (`STATE_DIR` note above is obsolete since K-65 refined.)
- 2026-11-30 — Phase D conditional items done (lint 0 warnings, DataTable + UserService split). Only the deploy session remains; then delete this plan and repoint ROADMAP.
