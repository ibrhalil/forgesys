# Karar Kayıtları (Decision Log)

> Bu dosya ForgeSys'un mimari/teknik kararlarının (K-XX), risk kayıtlarının (RISK-XX) ve teknik borçlarının (DEBT-XX) tek merkezi. ID'ler karar verildiği sırayla artar, değişmez.
>
> **Kayıt boşluğu notu:** Bu dosyada bulunmayan ID'ler (ör. K-1..K-14, K-17, K-31, RISK-1/2/4..9/11/12, DEBT-1..6/8/9) ilk yaygın review'dan (2026-07) öncesine aittir ve back-fill edilmedi — yeni kayıtlar için **KULLANILMAZ**; kayıtlar mevcut en yüksek ID'den devam eder.
>
> Uygulama detayları (kod konvansiyonları, endpoint kataloğu, gotcha'lar) modül `AGENTS.md`'lerinde yaşar — bu dosya kararın **bağlam + sonuç**'unu taşır.

## Format

Her kayıt: **Bağlam** (problem/ikilem) → **Karar** (ne seçildi, neden) → **Durum** (Uygulandı / Planlandı / İptal / Açık) → **Etki** (dikkat edilecekler).

---

## Dondurulmuş Kararlar (tekrar tartışılmaz)

Standart haline gelmiş kararlar. Yeni gereksinim bunlardan biriyle çelişirse = yeni K-XX kaydı gerekir.

| # | Karar | Kaynak |
|---|-------|--------|
| 1 | Multi-tenancy = schema-per-tenant | ARCHITECTURE.md |
| 2 | Registry'ler kodda (enum / final-class katalog) — DB katalog tablosu yok | K-16 |
| 3 | Modül migration'ları `db/migration/module/<key>` + per-module Flyway history (pm istisna: tenant baseline'da, `ownMigrations=false`) | K-16 |
| 4 | Auth = RS256 JWT cookie + opaque refresh (Redis, rotasyon + reuse detection) | K-34 |
| 5 | Revoke = `tokenInvalidBefore` (user-scoped) + `jti` blacklist (granular) | RISK-21 + K-34 |
| 6 | RBAC = `@PreAuthorize` + `{module}:{resource}:{action}` namespace | K-26 |
| 7 | Authority çözümlemesi = DB-driven (direct + active group + transitive parent) | K-26/K-35 |
| 8 | Admin = `all_permissions` flag (implicit süper-kullanıcı) | K-35 |
| 9 | LastAdminGuard write path'lerde (son aktif admin kaybedilemez) | RISK-35 |
| 10 | Plan/module limitleri = soft-block 403, veri asla gizlenmez | K-15/K-16 |
| 11 | Wire contract = `PageResponse` + `ApiErrorResponse` + stable `ErrorCode` (K-52 bilinçli istisna: pre-prod'da `CUSTOM_APP_*` wire yeniden adlandırma) | K-37 |
| 12 | Sort/filter = whitelist + `FilterFieldSet` alan kayıtları (K-49) + `sq` blob wire (K-55); kayıt jpamodelgen isim sabitleriyle | K-49 + backend/AGENTS.md |
| 13 | Frontend = data-driven routing + RequirePermission + TanStack Query + Zustand | frontend/AGENTS.md |
| 14 | Auth transport = httpOnly cookie + transparent refresh | K-34 |
| 15 | Migration sürümleme = location başına tek `V1` baseline + `V2+`; **ilk prod deploy'dan sonra mevcut migration'lar değişmez/birleşmez** | K-36 |
| 16 | Test stratejisi = H2 default + gated gerçek PG/Redis IT | RISK-20 |
| 17 | JSONB = düz `String` + `columnDefinition="jsonb"` + `@JdbcTypeCode(SqlTypes.JSON)` bağlama (hypersistence-utils yok; global `stringtype` bayrağı yok) | K-15 + K-61 |
| 18 | DTO mapping = manuel `toResponse` (MapStruct iptal) | K-37 |
| 19 | Şifre = Peppered BCrypt(12) | K-23 |
| 20 | Audit = `@AuditLog` AOP + append-only DB trigger + delta kaydı | K-19/K-27 |
| 21 | Speculative kod eklenmez; ölü kalan kaldırılır (planlar burada yaşar, kodda değil) | K-38 |
| 22 | API konvansiyon: `PageResponse` standart (belgeli pick-list istisnaları), tek `/me`, DELETE→204, controller adı = path namespace, DTO record (`Map` dönüş yok) | K-37 |
| 23 | Frontend: strict TS + yeni feature'da test zorunlu; liste-sayfa scaffold'u `useListPageState` üzerinden | K-39 |
| 24 | Startup runner'ları projection yükler; paylaşılan çözümleme zincirleri tek kaynakta yaşar | K-40 |
| 25 | Proje tipi kataloğu aktif modül registry'sinden türer; içerik varken tip değişimi yasak (409); link katmanı talep-kapılı | K-45 |

---

## Mimari Kararlar (K-XX)

### K-15
**Custom App Builder (Notion-style)**
- **Bağlam:** Tenant'lar sabit built-in modüller dışında kendi mini-uygulamalarını (esnek veri modeli + view'ler) yaratabilmeli.
- **Karar:** JSONB EAV modeli — `t_custom_apps`/`t_custom_app_properties(config jsonb)`/`t_custom_app_records`/`t_custom_app_record_values(value jsonb, GIN)`/`t_custom_app_views(config jsonb)`. Property tipleri TEXT/NUMBER/SELECT/DATE/USER/RELATION (FORMULA erteli — yaratma reddedilir). View config structured JSON DSL (serbest expression dili yok → injection yüzeyi yapısal olarak kapalı). JSONB search native PG (`CustomAppRecordSearchExecutor` — PG-only, H2'de koşmaz). Plan limitleri `PlanDefinition` registry'sinde, soft-block 403.
- **Durum:** UYGULANDI (backend 2026-08-22; UI K-42, 2026-08-23).
- **Etki:** Value satırları soft-delete'siz (clear = satır silinir). JSONB mapping düz String + `@JdbcTypeCode(SqlTypes.JSON)` ([K-61](#k-61); önceden `stringtype=unspecified`). Doğrulama: `CustomAppIT` (gated gerçek PG).
- **K-45 amend:** CustomApp'ler `APPS`-tipli proje konteynerinde yaşar (`t_custom_apps.project_id`); CustomApp ağacı topolojisi (Property/Record/Value/View) ve plan limitlerinin tenant-seviyesi sözleşmesi değişmez.

### K-16
**Plan Bazlı Modül Aktivasyonu**
- **Bağlam:** Tüm tenant'lar tüm modülleri kullanmamalı; Free/Pro/Enterprise planları erişimi belirlemeli.
- **Karar:** `t_plans`/`t_subscriptions`/`t_tenant_modules` (public `V2`). Registry kodda (`ModuleDefinition` + `PlanDefinition` enum — DB katalog tablosu YOK). Modül migration'ları `db/migration/module/<key>` altında (core `tenant/` ağacı DIŞINDA — Flyway scan recursive) + `flyway_schema_history_mod_<key>` bağımsız versyonlama. Transaction split: aktivasyon kaydı caller tx'ine katılır (FK-deadlock önleme), yalnız permission seed `REQUIRES_NEW`. Signup → FREE + default modüller; `ModuleSyncRunner` startup'ta mevcut tenantlara backfill/re-sync.
- **Durum:** UYGULANDI (2026-08-22). Finansal taraf (ödeme, plan değişimi, deaktivasyon) Faz 6.

### K-18
**Nginx ertelendi** — yerine geçildi → [K-62](#k-62) (Traefik).

### K-19
**3 Katmanlı Log**
- **Bağlam:** Kurumsal platform için farklı amaçlara hizmet eden ayrı log katmanları gerekli.
- **Karar:** (1) `t_audit_logs` (admin aksiyon; `@AuditLog` AOP ile yazılır; append-only trigger + yetki değişim delta JSON) (2) `t_login_history` (her login denemesi, success + failure; append-only) (3) `t_request_logs` (request metadata + high-risk yollarda maskeli body) + MDC traceId (`X-Request-Id`). Read side: `/audit-logs`, `/login-history`, `/request-logs` (`iam:audit:read`). Yazılar `REQUIRES_NEW` + best-effort.
- **Durum:** UYGULANDI (core 2026-07-27; request-logs katmanı K-27 ile 2026-08-23).
- **K-19 amend (2026-11-28):** `t_request_logs` yalnız `/api/**` isteklerini yazar — gömülü SPA (K-57) her asset/chunk indirmesi için bir INSERT üretiyordu (log gürültüsü + istek başına yazma). Body context yine her istekte temizlenir. Kilit: `RequestLogFilterChainTest.skipsWriteForSpaRequestsOnTenantHost`. **Retention:** `RequestLogPurgeJob` (günlük 03:30 UTC, tenant başına set-and-restore + try/catch) `forgesys.audit.request-log-retention-days` (default 90, `REQUEST_LOG_RETENTION_DAYS`) gününden eski satırları siler; `t_audit_logs`/`t_login_history` append-only kalır, purge edilmez. GET loglaması bilinçli olarak korunur (kullanıcı kararı 2026-11-28: "kim neyi görüntüledi" izi kalsın; tablo büyümesini retention sınırlar). **Index'ler (2026-11-29, tenant `V7`):** `path` (arayüz filtresi büyük/küçük harf duyarsız CONTAINS → B-tree kullanılamaz) ve `status` (düşük kardinalite) index'leri kaldırıldı; kalanlar `trace_id`/`user_id` (eşitlik) + `created_at` (sıralama, tarih aralığı, retention).

### K-20
**Admin/User/Log UI önceliği** — tarihî sıralama kararı (admin UI built-in modül UI'larından önce); UYGULANDI, güncel etkisi yok.

### K-21
**İki Fazlı Tenant Signup**
- **Bağlam:** Open endpoint'te ağır DDL (schema + Flyway) + subdomain squatting riski.
- **Karar:** Faz 1 `register` — hafif (PROVISIONING Company + `TenantVerificationToken`; admin credential'ları token'a pre-hash gömülür) + doğrulama linki maili. Faz 2 `verify` — kullanıcının linke tıklamasıyla senkron: CREATE SCHEMA + Flyway + admin user → ACTIVE. `suggest-subdomain` (Türkçe-aware slug).
- **Durum:** UYGULANDI.
- **Etki:** Token consume atomic conditional UPDATE (RISK-25). `CREATE SCHEMA` implicit commit → DEBT-10 kısmi. Mail gönderimi K-48 ile SMTP'ye geçti (prod `SmtpMailSender`; dev log, test in-memory).

### K-22
**Tenant Domain Handoff / Schema Archival**
- **Bağlam:** Aboneliği kapanan şirketin subdomain/schema değeri yeni kayıt olana serbest kalmalı; eski veri kaybolmamalı.
- **Karar:** Katman 1 — soft-delete partial index ile silinen değerler yeniden kullanılabilir (RISK-17, uygulandı). Katman 2 — fiziksel arşiv (`ALTER SCHEMA tenant_X RENAME TO tenant_X_archived`) + reaktivasyon onayı; platform admin tooling / Faz 6 kapsamı.
- **Durum:** PLANLANDI (katman 1 uygulandı).

### K-23
**Global Password Pepper**
- **Bağlam:** DB leak tek başına hash kırımına izin vermemeli. Per-tenant pepper ek key yönetim riski getirir, tehdit modeline ek katmaz → global.
- **Karar:** HMAC-SHA256 pre-hash (OWASP) + BCrypt(12); `{sf-peppered}` marker; legacy pepper'sız hash'ler geçerli + ilk login'de lazy rehash. Pepper env/config'ten; boş → startup fail-fast.
- **Durum:** UYGULANDI.
- **Etki:** Pepper rotasyonu desteklenmez (rotasyon = tüm pepper'lı hash'ler resetlenir; gerekirse özel akış tasarlanır — runbook ROADMAP'te). Pepper asla loglanmaz/commit edilmez.

### K-24
**System Tenant Bootstrap** — KALDIRILDI ([K-50](#k-50), 2026-08-26): yerine `public` şemasında platform kimlikleri + `PlatformAdminBootstrapRunner`. Eski `system` tenant satırı dokunulmadan kaldı.

### K-25
**Platform Admin Namespace**
- **Bağlam:** Tenant-scoped `iam:*` dışında cross-tenant işlemler (tüm tenant listesi, SUSPEND/TERMINATE) gerekli.
- **Karar:** `platform:company:read/write` namespace + `/api/v1/platform/companies`. `executeWithoutTenantContext` — **tek sanctioned** cross-tenant okuma yolu (başka yerde çoğaltılmaz).
- **Durum:** UYGULANDI. Bilinen zayıflık: RISK-18.

### K-26
**RBAC Enforcement (Method Security)**
- **Karar:** `@EnableMethodSecurity` + `@PreAuthorize("hasAuthority('{module}:{resource}:{action}')")` tüm admin endpoint'lerinde; self-service `/users/me/**` authenticated-only. Yetkisiz → 403 uniform shape.
- **Durum:** UYGULANDI.

### K-27
**Audit & Log Genişletmesi**
- **Karar:** (1) Başarısız login denemeleri de `t_login_history`'e yazılır. (2) High-risk endpoint'lerde request body maskeli loglanır (`forgesys.audit.high-risk-paths` config; `password`/`token`/`secret` → `[REDACTED]`). (3) `@AuditLog` AOP — explicit auditService çağrılarının yerine. (4) Anomaly detection passif (block değil, alert — K-29 besler). (5) Approval workflow (`t_pending_actions`, iki-admin onayı, config-driven).
- **Durum:** KISMEN UYGULANDI (2026-08-23): 1-3 + append-only trigger + delta kaydı + request-logs tablosu/endpoint/UI tamam. Kalan (bilinçli erteli, LOW): 4-5.

### K-28
**Session Management & Remote Revoke**
- **Karar:** Aktif session'lar Redis'te (her refresh token = session kaydı: device/ip/loginAt). Self (`/users/me/sessions`) + admin (`/users/{id}/sessions`) list/revoke; tenant-genel `/api/v1/sessions`; max concurrent limit (`forgesys.security.max-sessions`, en eski düşürülür). Revoke access token'ı anında düşürür (`tokenInvalidBefore` stamp). `t_sessions_log` tablosu **İPTAL** (`t_login_history`/`t_audit_logs` ile örtüşme).
- **Durum:** UYGULANDI (2026-07-30, K-34 altyapısı üstünde).

### K-29
**Notification Subsystem**
- **Bağlam:** Güvenlik olayları (şüpheli login, yeni cihaz, şifre/rol değişimi, bulk delete, session revoke) bildirim gerektiriyor.
- **Karar:** `NotificationService.send(userId, type, payload)` + iki kanal: in-app (`t_notifications`, polling; WebSocket Faz 5+) + mail (K-21 sender infra'sını paylaşır). Type catalog (SUSPICIOUS_LOGIN, PASSWORD_CHANGED, ROLE_ASSIGNED/REVOKED, SESSION_REVOKED_BY_ADMIN, ...). Per-user kanal tercihleri (`t_notification_preferences`). Template'ler `infra/templates/` (TR/EN).
- **Durum:** PLANLANDI. In-app kanalı bağımsız yapılabilir; mail SMTP'ye (Faz 5) bağlı. K-27 anomaly + K-28 revoke tetikleyicidir.

### K-30
**Activity Feed**
- **Bağlam:** Audit log admin forensics için; normal kullanıcıya "Ali X grubunu oluşturdu" tarzı insan-okur akış gerekli.
- **Karar:** Audit log üstünden **türetme** (view/sorgu — ayrı tablo erteli); `{action}_{entity}` template map (i18n) ile text üretimi; visibility scope (public/team/private); `/api/v1/activities` (sayfalı, filtreli).
- **Durum:** PLANLANDI.

### K-32
**`email_domain` kaldırıldı**
- **Bağlam:** `t_companies.email_domain` tek string — çoklu domain (holding) ve domain'siz kayıt (klüp) senaryolarını karşılamıyordu.
- **Karar:** Kolon + partial index DROP; entity field'ı kaldırıldı. 1:N org domains tablosu (custom domain doğrulama / LDAP-SSO ön koşulu) planlandıysa da **K-38 ile speculative kaldırıldı** — email-domain self-register akışı gelirse kendi `V2` migration'ıyla döner.
- **Durum:** UYGULANDI (kolon DROP; tablo K-38 ile kaldırıldı).

### K-33
**Nginx Gateway Topology** — İPTAL → [K-62](#k-62) (Traefik compose içinde, Cloudflare DNS-01 wildcard). Wildcard için DNS-01 gerekçesi K-62'de.

### K-34
**Redis Refresh Token + Rotation + Reuse Detection**
- **Bağlam:** Access token kısa ömürlü/stateless; uzun refresh + rotasyon + per-session logout gerekli; dead `t_refresh_tokens` tablosu vardı.
- **Karar:** Opaque refresh token, Redis'te **SHA-256 hash-at-rest**; atomik Lua rotasyon + reuse detection (ROTATED token tekrar sunulursa tüm session'lar revoke + `tokenInvalidBefore`). Transport: ayrı httpOnly cookie (`Path=/api/v1/auth`). `POST /auth/refresh` authorities'ı DB'den re-resolve eder (taze yetkiler + locked/disabled re-check). Per-session logout: access `jti` blacklist (Redis, TTL = access ömrü). Store impl'leri `@Profile`-split (Redis dev/prod, InMemory test — Docker'sız build).
- **Durum:** UYGULANDI (2026-07-30). `t_refresh_tokens` tablosu K-36 squash'ında silindi.
- **Etki:** Aynı tokenla eşzamanlı iki refresh reuse tetikler (grace window yok — client refresh'i serialize eder). Redis kesinti davranışı bilinçli: RISK-36.

### K-35
**`all_permissions` Flag**
- **Bağlam:** Runtime eklenen permission'lar Admin'e ulaşmıyordu; rol kurarken tüm permission'ları tek tek seçmek yorucuydu.
- **Karar:** `t_roles.all_permissions` — flag'li rol tenant'taki tüm permission'ları implicit taşır (`PermissionRepository.findAllNames`, parent-closure sonrası çözümlenir → parent'ı all-permissions olan rol de all-permissions). `RbacSeeder` Admin'i flag'li seed eder (explicit grant satırı yok → permission silme `in_use` bloğuna takılmaz); `PUT /roles/{id}/permissions` `{all:true}` kısayolu. Runtime permission create/rename → holder token revoke (immediacy).
- **Durum:** UYGULANDI (2026-07-31).

### K-36
**Pre-1.0 Migration Squash**
- **Bağlam:** Deploy edilmiş DB yokken migration geçmişi `V1..V8` birikmişti.
- **Karar:** Tüm pre-1.0.0 migration'lar alan-bazlı `V1.x` baseline ailesine indirildi (public: `V1`, `V1.1`; tenant: `V1`..`V1.3`). Ölü `t_refresh_tokens` + `RefreshToken` entity silindi; `version BIGINT NOT NULL DEFAULT 0` gömüldü; `baselineOnMigrate` kaldırıldı (fresh-DB-only). Yeni migration'lar `V2+`.
- **Durum:** UYGULANDI (2026-08-22; 2026-08-27'de location başına tek `V1__baseline.sql`'e indirildi). Pre-prod/fresh-DB-only — eski yerel DB'ler sıfırlanır.
- **K-36 amend (2026-11-29) — squash dönemi ilk prod deploy'la biter:** ilk prod kurulumundan itibaren commit'lenmiş hiçbir migration dosyası (public/tenant/module) düzenlenmez, birleştirilmez, yeniden numaralandırılmaz, silinmez; değişiklik yalnız yeni `V(n+1)` dosyasıyla gelir. Gerekçe: Flyway checksum uyuşmazlığı public şemada açılışı durdurur, tenant şemalarında ise `TenantMigrationRunner` hatayı tenant başına yutar ([RISK-37](#risk-37)) → sessizce eski şemada kalan tenant'lar. "Fresh-DB-only" ve yerel DB sıfırlama yalnız dev için geçerli kalır.

### K-37
**API/wire Tutarlılık Geçişi**
- **Bağlam:** 85 endpoint'te biriken konvansiyon sapmaları: bölünmüş sayfalama, çift `/me`, DELETE 200+body, session endpoint'lerinin 4 controller'a dağılması, `Map` dönüş.
- **Karar:** Tek seferlik geçiş (K-36 penceresi, deprecasyon yükü yok): `PageResponse` standart (belgeli `List` istisnaları: app properties/views + session listeleri), tek `/me` (`/users/me`), DELETE→204, controller adı = path namespace, class-level `@RequestMapping`, DTO record kuralı (MapStruct kökten iptal). Springdoc bu geçiştEN SONRA (K-41).
- **Durum:** UYGULANDI (2026-08-22).

### K-38
**Ölü/Speculative Kod Politikası**
- **Karar:** "İleride lazım olur" düşüncesiyle kod taşınmaz; planlar bu dosyada yaşar. Kaldırılanlar: `OrganizationDomain` + `t_organization_domains`, `OwnershipGuard`/`Ownable`, `Company.dbRole`, `User` token kolonları ×4, frontend `resendVerification`. Enum-değer düzeyi speculative'ler (`ProjectType.NOTES`, `PropertyType.FORMULA`) kalır. (K-45: `NOTES` anlamlı hale geldi, `APPS` eklendi — bu istisna kapandı; `FORMULA` kalır.)
- **Durum:** UYGULANDI (2026-08-22; baseline V1 checksum değişti → local DB reset).

### K-39
**Frontend Kalite Gate'leri**
- **Karar:** `tsconfig.app.json` `strict: true`; Vitest + RTL (yeni frontend feature'ı **testsiz merge edilmez**); 7× kopya liste-scaffold → `useListPageState` hook; i18n dictionary kalır (data'dır).
- **Durum:** UYGULANDI (2026-08-22). Node 20 pin'i test dep sürümlerini belirler (jest-dom 6 / jsdom 29 — Node ≥22 isteyen sürümler reddedilir).

### K-40
**Startup Projection + Tek Kaynak Çözümlemeler**
- **Karar:** Startup runner'ları entity değil projection yükler (`findAllTenantSchemas` — id+schemaName+status). Paylaşılan çözümleme zincirleri tek kaynakta: plan zinciri `PlanLimitService.tryActivePlan`, cookie helper `JwtCookieProperties`. InMemory/Redis rate-limiter refill çifti **bilinçli kalır** (Docker'sız test stratejisi; parity test ile korunur).
- **Durum:** UYGULANDI (2026-08-22; davranış değişikliği yok).

### K-41
**springdoc-openapi**
- **Karar:** springdoc **3.1.0** (SB4/Jackson 3 hattı — 2.x Jackson 2/SB3). Dev/test açık (`/swagger-ui.html`, `/v3/api-docs`), prod kapalı (`springdoc.api-docs.enabled=false` + `swagger-ui.enabled=false` → endpoint'ler unregister). `OpenApiConfig` global `cookieAuth` scheme (apiKey/cookie).
- **Durum:** UYGULANDI (2026-08-22).

### K-42
**Custom App Builder UI**
- **Karar:** Plan limit sayıları backend registry'sinden (`GET /apps/plan-limits`) — frontend'e sabit kopya YOK. Record edit PATCH partial-merge diff'iyle (yalnız değişen key'ler; required-clear bloklu). Bilinçli sadeleştirmeler: drag-drop YOK (select/move mover), expression editor YOK (structured DSL), CALENDAR'da kayıt aksiyonu YOK. Filter/sort client-side (`GET /records` tek sayfa, cap 1000 — `records/search` PG-only).
- **Durum:** UYGULANDI (2026-08-23).

### K-43
**Metrics Expose (Micrometer + Prometheus)**
- **Karar:** `micrometer-registry-prometheus` (BOM-managed). Exposure: dev/test `health,info,metrics,prometheus` same-port (scrape auth'suz); prod `health,info,prometheus` + **ayrı management portu 8081** expose-only (management child context'te security chain uygulanmaz → internal ağdan auth'suz scrape). Custom gauge: `forgesys.tenants.active`. OTel tracing erteli (K-33 ile birlikte değerlendirilecek).
- **Durum:** UYGULANDI (2026-08-23).

### K-44
**Notes Modülü**
- **Karar:** Standalone (`/api/v1/notes` + `/note-categories`) + tenant-shared görünürlük (pm deseni; ABAC erteli). Markdown editör: `react-markdown` + `remark-gfm`, `rehype-raw` BİLİNÇLİ yok → raw HTML render edilmez (XSS yüzeyi kapalı). Modül yapısı APPS deseni (`module/notes/V1__notes.sql` + bağımsız history). Default-aktif (`pm,apps,notes`; test fallback `pm` — H2'de modül migration örtük koşmaz). Bilinçli yapılmayanlar: WYSIWYG, full-text search (tsvector), not-başına unique başlık.
- **Durum:** UYGULANDI (2026-08-23).
- **K-45 revert:** Yerleşim standalone'dan project-scoped'a döndü — notlar `NOTES`-tipli konteynere çapalanır (`module/notes/V2`); flat endpoint'ler cross-container filtre görünümü olarak kalır (`?projectId=`). Tenant-shared görünürlük, markdown ve modül yapısı kararları yerinde.

### K-45
**Typed Project Container + 5 Katmanlı Sentez**
- **Bağlam:** pm/apps/notes üç ayrı üst-düzey yüzey olarak duruyordu; oysa ilk tasarım ("type-driven lightweight module system" — `ProjectType.NOTES` placeholder) modülleri proje *tipi* olarak düşünmüştü. Hedef: Jira (tip = davranış şablonu) ve Notion (esnek içerik) sentezi, üzerine kendi genişletilebilirlik eksenimiz. Notion/ClickUp/Jira/Linear/Odoo incelemesi: her ürün mimarinin farklı bir katmanında en iyi → sentez katmanlı kurulur.
- **Karar:** **5 katmanlı referans mimari** (katman = sorumluluk; taahhüt seviyeleri aşağıda):
  1. **Konteyner** (Jira + ClickUp): `Project` = abstract typed container; türsüz var edilemez (`project_type NOT NULL` zaten vardı). `TASKS | NOTES | APPS`; dual persona (TASKS → Jira-tarzı iş yönetimi, NOTES/APPS → Notion-tarzı workspace). `parent_project_id` nullable self-FK — hiyerarşi derinliği kullanıcı tercihi, sistem kısıtı değil (ClickUp'ın sabit 5 katman tuzağı yok). Tip yalnızca içerik davranışını belirler; yönetim/config sahipliği anlamı taşımaz (katman 5).
  2. **İçerik** (Odoo): her içerik tipi installable modülün arkasında; **tip kataloğu aktif modül registry'sinden türer** (`ModuleDefinition.projectType`: PM→TASKS, NOTES→NOTES, APPS→APPS; `GET /api/v1/projects/types`). Modül deaktif → tip seçilemez, o tipteki mevcut projeler read-only. Yeni built-in modül = sıfır model değişikliğiyle yeni proje tipi. Task project-scoped (hazır); **Note konteynere doğrudan çapalanır** (kategori `ON DELETE SET NULL` olduğundan kategori bağı yeterli değil; kategori opsiyonel, verilirse aynı projede olmalı); CustomApp `APPS`-koleksiyon konteynerine çapalanır (bir projede N app).
  3. **Görünüm** (Linear): kayıtlı görünümler konteynere sekme olarak eklenir — CustomAppView'in *DSL konsepti* yeniden kullanılır, *tablo soyutlaması* genelleştirilmez (erken soyutlama = kırılganlık). Sıradaki artış (Faz 2), taahhütsüz.
  4. **Bağlantı** (Notion): `t_links` polymorphic link katmanı (`source_type/source_id + target_type/target_id`) — **talep-kapılı**: gerçek çapraz-tip bağlama ihtiyacı doğmadan inmez (#21). Dondurulmuş şartları: FK YOK (polymorphic FK = kırılgan), yazım-anı varlık kontrolü, çift yönlü kompozit indeks + çift yönde sayfalama, source purge'u ile aynı transaction'da öksüz temizliği, trigger/async çapraz-modül senkron YASAK.
  5. **Yönetim ekseni** (Jira team/company-managed): **non-goal** — proje-lokal vs tenant-global yapılandırma sahipliği bu mimaride yer almaz.
  **Faz 1 taahhüdü (katman 1+2):** `tenant/V3` (`parent_project_id` + `is_default` + tip başına partial unique default); `module/notes/V2` + `module/apps/V2` (`project_id` NOT NULL FK + backfill). Her not/özel uygulama bir konteynerde yaşar; tip başına tek "Genel" default (modül aktivasyonunda idempotent ensure). Nested API TaskController deseni (`/projects/{id}/notes|note-categories|custom-apps`); flat `/notes` `/custom-apps` cross-container filtre görünümü olarak kalır (`?projectId=` — backward compat). Guard'lar: içerik varken tip değişimi 409; parent döngüsü 409; default konteynerin tipi/parent'ı değişmez. Plan limitleri tenant-seviyesinde kalır; Faz 1'de agregasyon YOK.
- **Durum:** UYGULANDI (Faz 1, 2026-08-23). Yan karar: proje adı benzersizliği **tip bazlı** (`uk_projects_type_name (project_type, name)`) — NOTES/APPS default'ları aynı "Genel" adını taşıyabilir. Faz 2 (görünüm sekmeleri) ve Faz 3 (`t_links`) taahhütsüz yön.
- **Etki:** Migration sıralama güvencesi: `TenantMigrationRunner` (`@Order(2)`) core'u, `ModuleSyncRunner` modülleri koşturur → `tenant/V3` her zaman `module/*/V2`'den önce iner; module V2 `is_default`'a güvenle başvurabilir. Bağımlılık yönü tek yönlü: içerik repoları konteyneri bilir; görünüm/link katmanları konteyner+içeriği bilir, tersi asla (cyclic dependency yasağı katmanlararasında da geçerli). `ProjectType.NOTES` (K-38 istisnası) anlamlanır; `APPS` eklenir. Üst nav `/notes` `/custom-apps` girdileri cross-container görünüm olarak yaşar (project-first navigasyonla çelişmez).

### K-46
**CI Path-Based Job Filtreleme**
- **Karar:** CI'a `changes` job eklendi (saf git-diff, üçüncü parti action yok): PR'da hedef branch ucuna üç-nokta diff, push'ta `event.before` diff'i. Job-level `if` gate'leri: `backend`+`integration` → `backend|common|persistence/**` + kök `pom.xml`/`mvnw`/`ci.yml`; `frontend` → `frontend/**` + `.npmrc`/`.nvmrc`/`ci.yml`; `docker` → backend||frontend||`Dockerfile`/`.dockerignore`/`docker-compose*` (docs-only push'ta imaj basılmaz). Base çözülemezse (yeni branch, force push) fail-safe: tüm dosyalar değişmiş sayılır. `integration` her backend değişikliğinde koşmaya devam eder (tenant izolasyonu kritik).
- **Durum:** UYGULANDI (2026-08-24).
- **Etki:** Workflow-level `on.paths` BİLİNÇLİ kullanılmadı — job-level skip required check'ler açısından success sayılır, workflow-level skip pending'te asılı kalır. `docker` `!cancelled()` + failure/cancelled guard'larıyla skip-propagation'a karşı korunur. Docs/infra-only değişiklikler hiçbir job tetiklemez.

### K-47
**Provisioning'te Sample Data Seeding (Linear deseni)**
- **Karar:** Yeni tenant ilk login'de bomboş ekranlarla değil, öğretici örnek veriyle karşılaşır. Seeding Java tarafında (`TenantSampleDataService`), provisioning akışında — mevcut service'ler yeniden kullanılır (authority kontrolleri controller katmanında olduğundan sistem-context çağrı 403 üretmez; `@AuditLog` actor fallback `"system"`). Dil EN sabit string (tenant verisi, UI değil → i18n bilinçli YOK). Kapsam: pm (1 TASKS proje + 4 görev), notes (2 kategori + 2 not), apps (1 app + 3 property + 2 view + 4 kayıt) — FREE plan limitleri içinde.
- **Zamanlama (kritik):** Seed provisioning transaction'ı COMMIT ettikten sonra koşar (`TransactionSynchronization.afterCommit`, senkron — aynı istek). Seed kendi REQUIRES_NEW tx'ini açar (RISK-26 — outer session public-pinli) ve bu tx'in `t_tenant_modules` aktivasyon kayıtları ile `t_subscriptions` FREE satırını GÖRMESİ gerekir (`ProjectService.assertTypeActivatable` + `PlanLimitService.activePlan` kapıları); read-committed altında aynı-tx çağrı bu satırları göremez → sessiz MODULE_NOT_ACTIVE / SUBSCRIPTION_NOT_FOUND başarısızlığı.
- **Gate + fail-safe:** `forgesys.provisioning.sample-data.enabled` (`FORGESYS_SAMPLE_DATA`, default true; test profili false). İki katman fail-safe: `seedForCompany` içi catch (warn log) + afterCommit callback'inde catch — seeding hatası provisioning'i asla kırmaz.
- **Reddedilen alternatifler:** Flyway `afterMigrate`/seed migration — `TenantMigrationRunner` tüm eski tenantlara uygular (mevcut tenantların verisi değişmez ilkesi ihlal); frontend mock — gerçek veri değil, kalıcı değil, öğretici değil.
- **Durum:** UYGULANDI (2026-08-24).

### K-48
**User Lifecycle + Mail (SMTP, email doğrulama, password reset)**
- **Karar:** Tek epikte üç blok: (1) SMTP mail altyapısı, (2) tenant içi email doğrulama, (3) self-service password reset — hepsi ortak token altyapısını paylaşır.
- **Mail kanalı:** `service/mail/` altında port+adapter: `MailSender` arayüzü, profile-split implementasyonlar — prod `SmtpMailSender` (`spring-boot-starter-mail`; startup'ta `MAIL_HOST` fail-fast, send'de fail-loud — sessiz mail kaybı retry edilebilir hatadan kötü), dev `LogMailSender`, test `InMemoryMailSender`. Eski URL-only K-21 `VerificationSender` üçlüsü kaldırıldı. Şablon motoru BİLİNÇLİ YOK (Thymeleaf reddedildi — yeni bağımlılık): classpath `mail/<key>.<lang>.html` + `{{token}}` string replacement; expression language olmadığından şablon içeriği kod çalıştıramaz. Prod override: `forgesys.mail.templates-dir` → `infra/templates/` (eksik dosya classpath'e düşer).
- **Token altyapısı:** `t_auth_tokens` (tenant V4; `purpose` EMAIL_VERIFY\|PASSWORD_RESET, `token_hash` UNIQUE, single-use `used_at`) + `UserTokenService`. RISK-30 konvansiyonları birebir: yalnızca SHA-256 digest DB'de, raw token yalnızca mail linkinde. Re-issue aynı purpose'ın outstanding tokenlarını geçersiz kılar (supersede-on-reissue — en yeni link çalışır). Consume atomik conditional UPDATE ([RISK-25] pattern).
- **Link yapısı:** `MailLinkBuilder` — link subdomain-anchored (`{sub}.{host}[:{port}]{path}?token=`): `app-base-url` host'unun önüne subdomain eklenir; subdomain schema adından ters-fold ile türetilir (`_`→`-`; unique çünkü subdomain'de `_` yasak). Böylece kullanıcı linke tıklayınca frontend tenant subdomain'inden yüklenir ve `POST /auth/*` isteği `TenantFilter` tarafından çözülür — body'de tenant taşıma gereksiz.
- **Email doğrulama = OPSİYONEL politika (ürün kararı):** doğrulanmamış kullanıcı login olabilir; `emailVerified` rozet + admin resend (`POST /users/{id}/resend-verification`, `iam:user:write`, zaten verified ise 409). Zorunluya çevirme noktası: `AuthService.login`'e tek kontrol. Create'te mail best-effort afterCommit (kullanıcı yaratımı SMTP'ye bağımlı değil); resend fail-loud (tx + token rollback). `POST /auth/verify-email` public; already-verified idempotent başarı.
- **Password reset:** `POST /auth/forgot-password` HER ZAMAN 200 — unknown/disabled adres ve mail hatası birbirinden ayırt edilemez (enumeration yok; SMTP-down durumunda 200-vs-500 varlık sızıntısı da kapalı). `POST /auth/reset-password`: consume → peppered hash → tam session revoke zinciri (admin reset ile aynı: `tokenInvalidBefore` + refresh drop) → audit `user_password_reset_self` (actor unauthenticated → "system"). Rate-limit scope'ları: `verify-email`, `forgot-password`, `reset-password`.
- **Purge:** `TokenPurgeJob` (ilk `@EnableScheduling`; `@Profile("!test")`) günlük 03:00 UTC iki aileyi süpürür: public signup tokenları + her tenant şemasındaki `t_auth_tokens` (set-and-restore TenantContext iterasyonu, per-tenant try/catch; tenant tx'i `UserTokenService.purgeStaleForCurrentTenant`). Retention default 7 gün.
- **Durum:** UYGULANDI (2026-08-25).

### K-49
**Projection-First Liste Okuma Yolu + "Gösterilen Her Kolon Filtrelenebilir/Sıralanabilir"**
- **Bağlam:** User directory `@Immutable @Subselect` read model'i (`UserDirectoryView`) Specification tabanlı filtre motoruyla buluşabilen tek çözümdü — ama bu, join'li kolonların (`projectName`, `categoryName`), koleksiyon verisinin (`roleCount`, üyelik) ve `q` alan hedeflemesinin motorun dışında kalması demekti; "tabloda gösterilen her kolon filtrelenebilir ve sıralanabilir olmalı" hedefi yapısal olarak karşılanamıyordu. Ayrıca frontend'in smart-search alan seçimi yalnızca localStorage'a yazılıyor, sunucuya asla gitmiyordu.
- **Karar:**
  1. **Okuma yolu konvansiyonu:** DB-backed tüm listeler paylaşımlı `web/projection/ProjectionListQuery` executor'ından geçer — EntityManager + Criteria + `cb.construct(DTO)` (entity hydration yok, N+1 yapısal olarak imkânsız) + aynı predicate ile count query + sort çevirisi. **Düzlük kuralı:** to-many join yasak (satır çoğaltır, paging/count bozar); koleksiyon verisi yalnızca skaler subquery / EXISTS ile. Feature başına küçük executor sınıfı (`UserDirectoryQueryExecutor`, `GroupListQueryExecutor`, ... — `CustomAppRecordSearchExecutor` deseninin genelleştirilmesi). `UserDirectoryView` + repository silindi; `@Immutable @Subselect` view entity artık **istisna**dır (yalnızca çok daha karmaşık/yoğun tablolar için).
  2. **Motor alan kind'leri:** `FilterFieldSet` dört kayıt türü kazandı — DIRECT (kök attribute), JOINED (to-one LEFT join yaprağı; `@SQLRestriction` ON'a uygulanır), SUBQUERY (correlated skaler: count, FK-kolon üzerinden isim çözümü), MEMBERSHIP (koleksiyon üyeliği: `IN`/`NOT_IN`/`IS_NULL`=boş/`IS_NOT_NULL` → correlated EXISTS; **inverse form** join tablosu diğer tarafta sahipliğiyken — grup üyeleri `User.groups`'ta). MEMBERSHIP sıralanamaz/s aranamaz; `sortable` bayrağı alan bazınaindi. Yeni tipler: `DATE` (LocalDate), `INT`. Wire adları düz kalır — nested `a.b` path yasağı değişmedi (SortGuard).
  3. **Koleksiyon gösteren kolonlar (Notion/Jira/Odoo sentezi):** count çipi kolonu `roleCount`/`memberCount` NUMERIC filtre+sort alır; üyelik filtresi (`roleIds IN [...]` / `IS_EMPTY`) çoklu kayıt seçiciyle gelir — ikisi birden ("option C").
  4. **qFields (smart search gerçek oldu):** `SearchRequest.qFields[]` + GET `?qFields=` — `q` OR-CONTAINS araması yalnızca seçilen searchable alanlara daralır; unknown/non-searchable alan 400. SearchInput popover'ındaki alan listeleri backend searchable kayıtlarıyla birebir hizalanır (anahtarlar = wire değerleri).
  5. **POST /{resource}/search her liste yüzeyinde** (additive): frontend konvansiyonu — feature api'sinde tek entry point (`searchOrList`); legacy toolbar parametreleri (categoryId, pinned, projectId, success...) filtre yokken bookmarkable GET olarak kalır, kolon filtresi devreye girince hepsi EQ clause olarak POST gövdesine katlanır.
  6. **platform companies** sayfalama+motora alındı (son K-37 ihlali kapandı; `List`→`PageResponse` breaking — frontend tüketicisi yoktu).
- **Reddedilen alternatifler:** Spring Data interface projection + sabit `@Query` — dinamik filtre/sort motorunu devre dışı bırakır; Querydsl/Blaze-Persistence — yeni bağımlılık (#21); JOIN-bazlı to-many filtreleme — distinct + satır çoğaltma sorunları; `searchFields`'in localStorage-only kalması — ölü UI.
- **Etki:** `GroupService` N+1 öldü (satır başına 2N+1 → sayfa başına sabit 3 sorgu); notes/apps isim çözümü batch'ten DB subquery'sine indi (filtrelenebilir de oldu); request-log `status` STRING→INT tip hatası düzeldi (sayısal karşılaştırma); role/group/app count'ları artık soft-deleted üyeleri dışlar (entity-path `@SQLRestriction` — eski native count ham join satırını sayıyordu; bilinçli semantik iyileştirme). Frontend: DataTable opt-in kolon filtresi popover'ı (`ColumnFilterButton`), tip bazlı değer kontrolleri, `filter.*` i18n namespace. Audit üçlüsünde `ipAddress`/`traceId`/`reason`/`userAgent` ilk kez filtrelenebilir.
- **Durum:** UYGULANDI (2026-08-26).

### K-50
**Platform Süperadmin + Servis Hesapları (global kimlik)**
- **Bağlam:** K-24'ün system tenant admin'i sıradan bir tenant kullanıcısıdır; tenant'lara giremez, abonelik/modül yönetemez, programatik (agent) erişim sunamaz. Kullanıcı ihtiyacı: tüm kapsamda (tenant yaşam döngüsü + tenant içine tam erişim + rapor + impersonation) platform süperadmin'i ve API ajanı servis hesapları.
- **Karar:** "User-per-tenant" kuralı *tenant verisi* için korunur; **platform kimlikleri** `public` şemasında global yaşar. (1) `public/V4__platform_identity.sql` (2026-08-27 consolidation'da `public/V3__platform_identity.sql` oldu): `t_platform_users` (HUMAN|SERVICE) + `t_platform_api_keys` (prefix + SHA-256 hash, `TokenHasher` reuse; raw key yalnızız bir kez gösterilir) + `t_platform_audit_logs` (append-only). (2) Ayrı auth yüzeyi `/api/v1/platform/auth/*` + `sf_platform_*` cookie'leri (path `/api/v1/platform`); JWT'de `scope=platform`, `tenant` claim YOK; Redis refresh store `tenant="platform"` marker'ıyla paylaşılır. Platform bootstrap K-24 pattern'i (`forgesys.bootstrap.platform-admin.*`; self-signup yok). (3) Platform permission kataloğu kodda (7 isim); v1'de her HUMAN implicit süperadmin, SERVICE scope'lu. (4) Cross-tenant erişim **token exchange** ile — API mirroring YOK: switch code (Redis, 30sn, tek kullanım) → `/auth/platform-switch` → hedef tenant'ın en eski admin-capable kullanıcısını bürüyen kısa ömürlü JWT (`act` claim = gerçek aktör, `tenant` claim = hedef şema → RISK-19 doğal geçer; refresh YOK; çıkış jti blacklist). Planlanan ADMIN/FULL modları çöktü: `all_permissions` admin zaten tüm tenant yetkilerini çözdüğünden ikinci mod ölü kod olurdu (#21). (5) Servis hesapları `X-API-Key` ile stateless auth (JWT yaşam döngüsü yok). (6) **K-24 kaldırılır** (`SystemAdminBootstrapRunner` + `provisionSystemTenant`; mevcut `system` tenant DB satırı dokunulmadan kalır) ve **RISK-18 kapanır** (`platform:*` tenant seed'i durur + mevcut şemalardan temizlenir). Kullanıcı onayı: global kimlik (public şema) + impersonation + tam kapsam (lifecycle/iç erişim/rapor) + UI dahil.
- **Durum:** UYGULANDI (2026-08-27).
- **Etki:** `JwtAuthenticationFilter`'a `scope=platform` dalı — tenant `tokenInvalidBefore` lookup'ı `public.t_users`'ı hedefler, platform token'ında tablo yok hatası verir; dal lookup'tan ÖNCE ayrılmalı. `TenantFilter.shouldNotFilter` += `/api/v1/platform/**` (platform API tenant-agnostik). `/auth/platform-switch` normal tenant akışında kalır (permitAll, hedef subdomain host'ta koşar). H2'de switch akışı test edilemez (search_path yok) → gated PG IT (`forgesys.pg.it`). Yeni public migration K-50 kapsamında onaylı (ask-first kuralı yerine getirildi).

### K-51
**Platform Mail Test Yüzeyi + Şablon Tek Kaynağı**
- **Karar:** (1) Platform konsoluna mail test sayfası (`/platform/mail`, `platform:mail:test` — katalogda 8. isim): `GET /mail/info` (aktif kanal + from + dil + şablon dizini + şablon kataloğu), `POST /mail/preview` (gönderim YOK, örnek veriyle render), `POST /mail/test-send` (aktif sender üzerinden gerçek test maili; `platform_mail_test_sent` platform audit kaydı; yanıt kanalı echo'lar — SMTP dışı profilde "gönderildi"nun ne anlama geldiği görünür). (2) `MailSender` portuna `channel()` tanımlayıcısı; `MailMessage`'a opsiyonel `language` override'ı (eski 6 argümanlı constructor korunur — mevcut çağrı yerleri değişmez; render öncelik message → configured default). (3) **Şablon tek git kaynağı `infra/templates/mail/`** (K-48'in "classpath kopyası resources'ta yaşar" detayını supersede eder): backend `maven-resources-plugin` (mevcut lifecycle plugin'i, yeni bağımlılık yok) dosyaları `process-resources`'ta `target/classes/mail`'e enjekte eder — jar kendi kendine yeterli kalır, test/cwd kırılganlığı yok, renderer/SmtpMailSender/MailTemplateRendererTest sıfır kod değişikliği. Dev: `templates-dir: infra/templates/mail` (repo-kökü-göreli, `logging.file.path` deseni — rebuild'siz canlı düzenleme önizlemeye yansır); prod: compose `MAIL_TEMPLATES_DIR=/templates/mail` (mevcut ro mount'u ilk kez fiilen bağlanır). Runtime override semantiği değişmez: dosya bazında override, eksik dosya jar kopyasına düşer.
- **Kullanıcı kararları:** tam kapsam (bilgi+önizleme+gönderim); yeni yetki `platform:mail:test`; ön tanımlı+düzenlenebilir örnek veri; şablonlar tek kaynağa taşınır (kullanıcı "fallback korunur" alternatifini reddetti — build-enjeksiyonu riski ortadan kaldırır).
- **Durum:** UYGULANDI (2026-08-27).

### K-52
**Tenant "app" kavramı → "custom app" yeniden adlandırma**
- **Bağlam:** Tenant'ların Notion-tarzı yarattığı yapı "app" adını taşıyordu; hem `apps` modülü (App Builder) hem genel yazılım anlamındaki "app" ile sürekli karışıyordu.
- **Karar:** Kavram system-wide `CustomApp` oldu — entity'ler (`CustomApp`, `CustomAppProperty`, `CustomAppRecord`, `CustomAppRecordValue`, `CustomAppView`), tablolar (`t_custom_apps` ailesi, tüm `uk_/idx_/fk_` adları, `custom_app_id` sütunu), URL'ler (`/api/v1/custom-apps/**`, `/api/v1/projects/{id}/custom-apps`), permission'lar (`apps:app:*` → `apps:customapp:*`; `apps:record:*` değişmez), `ErrorCode`'lar (`APP_*` → `CUSTOM_APP_*`, wire kodları dahil — **frozen #11 bilinçli istisnası**, pre-prod), plan limit alanları (`maxCustomApps`/`maxRecordsPerCustomApp`), RELATION config anahtarı (`targetCustomAppId`), audit action'ları (`custom_app_*`, `entityType="CustomApp"`), frontend (`features/custom-apps/`, route `/custom-apps`, i18n `customApps.*`, TR "Özel Uygulama" / EN "Custom Apps"). **Modül anahtarı `apps` bilinçli olarak değişmedi** (klasör `module/apps/`, `flyway_schema_history_mod_apps`, `t_tenant_modules.module_key`, `ProjectType.APPS` DB değeri, `default-keys`).
- **DB stratejisi:** `module/apps/V1+V2` yerinde düzenlendi (K-36 pre-prod fresh-DB politikası) → **local Postgres volume reset zorunlu** (`docker compose down -v && docker compose up -d`); eski tenant şemalarındaki module history checksum'ları kırılır.
- **Durum:** UYGULANDI (2026-08-27).
- **Etki:** `t_audit_logs` geçmiş satırları append-only trigger nedeniyle eski adları taşır (`app_created`, `entityType="App"`) — geçmiş görünüm çift isimlidir; K-30 activity feed template map'i gelirse iki ismi de bilmelidir. Permission'lar insert-only seeder'dan geldiğinden fresh DB'de eski `apps:app:*` satırı kalmaz. Plan dosyası silindi.

### K-53
**Gerçek mail gönderimi — dev Mailpit + opt-in `smtp` companion profili + prod compose wiring**
- **Bağlam:** Mail altyapısı (K-48/K-51) tamamdı ama gerçek gönderim açılamıyordu: `docker-compose-prod.yml` `MAIL_*` env'lerini konteynere geçmiyordu (yalnız `MAIL_TEMPLATES_DIR`), dev'de ise `LogMailSender` profile-sabit'ti.
- **Karar:** (1) K-48 profile-split korunur, genişletilir: `SmtpMailSender` `@Profile("prod | smtp")`, `LogMailSender` `@Profile("dev & !smtp")`, `InMemoryMailSender` (`test`) değişmez — yeni **opt-in `smtp` companion profili** (`dev,smtp`) dev'de gerçek SMTP sağlar; `test`/`prod` ile stack edilmez (iki sender bean → ambiguity; prod zaten SMTP). (2) Yeni `application-smtp.yaml`: `spring.mail.*` ← `MAIL_*` env; default'lar dev-compose **Mailpit**'ine işaret eder (localhost:1025, auth/TLS kapalı; catch-all UI :8025) — env override ile herhangi bir relay/provider. Dev compose'a `mailpit` servisi eklendi (portlar yalnız 127.0.0.1'a bound — kutu ham token'ları tutar). (3) Prod compose app env'lerine `MAIL_HOST/PORT/USERNAME/PASSWORD/FROM/SMTP_AUTH/SMTP_STARTTLS` passthrough + `.env.example` mail bölümü. (4) Test aşaması stratejisi: kullanıcının kendi VPS + mevcut domain'i; mail için **izole alt domain** deseni (`mg.<domain>`: A + PTR + SPF + DKIM selector `forgesys._domainkey` + DMARC `p=none` ile başlangıç) ve app'in mevcut domain alt subdomain olarak çalışması (`BASE_DOMAIN=app.<domain>`, `APP_BASE_URL=https://app.<domain>` — wildcard DNS/TLS K-33'e bağımlı) → runbook: `docs/MAIL_RUNBOOK.md`.
- **Kullanıcı kararları:** lokal Docker SMTP (Mailpit) + prod'da kendi VPS'i; app bir süre mevcut domain'in subdomain'i olarak çalışacak; yönetilen sağlayıcı alternatifi runbook'ta not edildi.
- **Durum:** UYGULANDI (2026-08-27). Doğrulama: `MailSenderProfileSelectionTest` (dev→Log, dev,smtp→Smtp, prod→Smtp, test→InMemory).
- **Etki:** Gönderim hâlâ senkron (fail-loud, caller tx rollback — K-48 semantiği değişmedi); retry/outbox gerekirse ayrı karar. Plan kapatıldı (2026-08-27): dev Mailpit E2E doğrulandı; gerçek gönderim doğrulaması (VPS relay + mail-tester) ilk prod deploy'a ertelendi — kurulum rehberi `docs/MAIL_RUNBOOK.md`'de yaşar.

### K-54
**UI Tasarım Dili: karakteristik + tutarlı (S katmanı imza + D katmanı kontrat)**
- **Bağlam:** `SelectInput` stok react-select gibi render oluyordu (v5 `classNames` verilse bile emotion inline stiller Tailwind class'larını eziyordu); denetimde radius/focus/dolgu/disabled/checkbox konularında tüm primitive'lerde sapma bulundu. Kullanıcı direktifi: UI "agenttik" (yapay-zeka üretimi homojen görünüm) olmamalı, karakteristik olmalı.
- **Karar:** (1) **Karakter (S) — melez mühendis+marka:** Outfit display başlıklar (`--font-display`) + makine metası için sistem mono; radius kademesi 4/6/8/12 (Tailwind varsayılanları, kullanım disiplini — token override yok); hairline-öncelikli gölge (kart `shadow-sm`, popover `shadow-lg/10`, modal `shadow-2xl`); kare Badge (`rounded` + opsiyonel dot); aktif nav sol rayı; **solid raspberry primary** (`hover:bg-accent-deep` ton rampası); zemin çok hafif gül tonu (`--color-bg: #fdf2f6`); gradyan YALNIZ çapa kiremitlerinde (logo/auth hero/EmptyState); tek etkileşim rampası (hover `bg-main/5`/seçili `bg-accent/15`/focus `ring-2 ring-accent/50(-60)`/disabled `opacity-50`). (2) **Tutarlılık (D):** `components/ui/styles.ts` tek kaynak (`INPUT_BASE(_SM)`, `MICRO_LABEL`, `META_MONO`, popover tarifleri); SelectInput react-select **`unstyled`** moduna geçirildi (theme hex override silindi — koddaki tek hex ihlali), göstergeler Lucide; `accent-accent` tek checkbox mekanizması; bileşenlerde sıfır hardcoded hex. (3) **Yasak listesi** (slop tell'leri) `frontend/AGENTS.md`'de kontrat halinde: `rounded-2xl` yüzeyler, dekoratif kenar şeritleri, gradient buton/metin, glassmorphism, ghost-card, uppercase serpme, emoji ikon, mono-dekor. Kontratların tek kaynağı `frontend/AGENTS.md`; ThemeDemoPage canlı önizleme/ayar yüzeyi.
- **Kullanıcı kararları:** melez karakter yönü; zemin gül tonuna çalsın (kesin ton önizlemede); meta'larda mono; primary solid raspberry (gradyan reddedildi); popover iki kademeli radius sonra tek `rounded-lg`'de birleşti; SearchInput focus dili input kontratına tam bağlandı; kapsam tüm frontend; dokümantasyon AGENTS.md ağırlıklı.
- **K-54 amend (2026-08-28, kullanıcı incelemesi):** gradyan tamamen yasak — yalnız iki shell sidebar logo kiremidi + kenar rayı muaf; auth hero kiremitleri düz dolgu (`bg-accent` / `bg-accent-green/10` / `bg-danger/10`), gövde radial yıkaması kaldırıldı (düz zemin), EmptyState çıplak gri ikona döndü. Footer sözleşmesi kesinleştirildi: panel/kart footer'ları `mt-4 flex justify-end gap-3` + **md** butonlar — tek aksiyonlu footer'lar da (Change plan düzeltmesi), en sık aksiyon primary ve en sağda. Zemin tonu: gül (`#fdf2f6`) denendi, "her yer pembemsi" incelemesiyle reddedildi → **sky-50 `#f0f9ff`** (önceki `#e0f2fe`'den de açık; ThemeDemo Bölüm 4'ten canlı ayarlanabilir).
- **Durum:** UYGULANDI (2026-08-28).
- **Etki:** Tüm `ui/` primitive'leri ve feature yüzeyleri yeni kadde/rampa değerlerine taşındı; mevcut test süiti yeşil kalmalı, class assertion'ları güncellenebilir. Bg tonu ThemeDemoPage preset'leriyle canlı ayarlanabilir.
- **K-54 amend 2 (2026-11-28, kullanıcı onayı — "minimal, yapay-zeka şablonu gibi sabit öğeler yok"):** (1) **Fontlar self-hosted** (`src/assets/fonts/`, OFL; latin + latin-ext) — Google Fonts jar CSP'sine (`font-src 'self'`) takılıyordu, prod'da Outfit/Inter hiç yüklenmiyordu. `--font-sans` kontrata hizalandı (gövde Inter; Outfit-önce token K-54 öncesinden kalmaydı). (2) **Dark theme:** aynı token'lar koyu değerlerle; bileşenler temaya dallanmaz. Varsayılan `system` (`prefers-color-scheme`, CSS-only → yükleme flaşı yok), `data-theme` light/dark zorlar (`sf_theme`, sidebar `ThemeToggle`). Accent koyu `#db2f6f` (beyaz-üstü 4.5:1 AA; surface-üstü metin 3.9:1 — UI/büyük metin). Accent zemin üstü metin her temada `text-white` (önceki `text-surface` koyu temada kararıyordu). (3) **Mobil:** `md` altı kontrolsüz DataTable otomatik kart görünümü + kart modunda sort/filtre şeridi. (4) **Dashboard/stat banner eklenmedi** — ana sayfa Projeler kalır (yasak listesi ile tutarlı). (5) AuthCard glassmorphism kaldırıldı (yasak listesi ihlaliydi).

### K-55
**Birleşik SearchQuery + URL state (`sq` base64url blob) — liste ekranları**
- **Bağlam:** Liste ekranlarının filtre/sort/page state'i URL'e yansımıyordu (yalnız localStorage) — görünümpaylaşılabilir-link yoktu; istemci api katmanı GET-düz-param vs POST /search dallanması taşıyordu. LLM kaynaklı "ideal tablo" denetimi, K-49'un zaten tek server-side list-query sistemi olduğunu doğruladı; gerçek boşluk URL state + sonradan bulk/export/saved-views için ortak serileştirme çekirdeğiydi.
- **Karar:** (1) Filtre/sort/page/arama state'i **tek versiyonlu JSON** (`{v:1, page, size, sorts[], q, qFields[], filters[]}` — backend `SearchRequest` şekli) → UTF-8 → **base64url (paddingsiz)** → tek `sq` parametresi; tarayıcı URL'i ve hedef `GET ?sq=` wire kontratı aynı codec'i paylaşır. (2) `useListPageState`'e opt-in `syncUrl` (default false): mount önceliği URL > storageKey > varsayılan; yazmada `replaceState`, commit'te (filtre/sort/page/size/qFields) `pushState`; popstate görünümü geri yükler, çıplak URL'e dönüş varsayılanlara döner. (3) Decoder şema-tolerant: bilinmeyen alanlar yok sayılır, `v≠1`/bozuk/kap-aşımı → sessizce varsayılan (paylaşılan linkler şema evriminden etkilenmez); encoder 4096 char cap'i aşarsa URL yazılmaz. (4) Kapsam **B** onaylandı: `sq` API wire kontratı olacak (BE ayrı session'da: merkezî resolver + `forgesys.web.search-query.max-length` + sq varsa düz parametreler yok sayılır; `POST /search` uçları KALICI). (5) Bulk operasyonlar **id listesi** ile (kullanıcı kararı — bulk-by-query önerisi reddedildi); "eşleşen tümünü seç" ertelendi/capped.
- **Kullanıcı kararları:** kapsam doğrudan B; page blob içinde; replace/push history standardı; POST kalıcı; bulk ids ile; adım sırası onaylandı (0: URL state → 1: durum üçlüsü → 2: satır detayı → 3: selection+bulk → 4: export CSV → 5: multi-sort/refresh/sticky/primitifler → 6: saved views; pilot `/request-logs`, her adım sonrası yayılım).
- **Durum:** UYGULANDI (2026-08-28): BE `?sq=` resolver (19 GET ucu; service-accounts yalnız paging/sort, custom-app records dışarıda) + FE codec/URL senkronu; liste sayfalarında skeleton/keep-previous/error+retry, satır Drawer'ı, seçim/bulk, CSV export, multi-sort, auto-refresh, saved views.
- **Revizyon (2026-08-28):** `sq` blob'u yalnız **filtre** kısmını taşır (`{v,q,qFields,filters}`); page/size/sort wire'da ve tarayıcı URL'inde **düz parametre** (`?page=&size=&sort=f,dir`, tek `SortGuard`/Pageable yolu). Kök neden: FE `dir` ↔ BE `direction` uyuşmazlığı Jackson 3'te sessizce yok sayılıp her sıralamayı ASC yapıyordu; Spring-native sort formatı bu hata sınıfını yapısal olarak kapatır. `SortState.direction` adı kalıcı.
- **Etki:** Liste wire kontratı tek kodcit (base64url `sq`); POST /search kalıcı; düz-param GET'ler bookmark uyumu için kalır (FE kullanmaz). **Açık takipler:** sticky header (kapsayıcı yeniden yapısı — tablo modu sanallaştırmayla geldi, K-56), bulk BE endpoint'leri (users pilotı), ~~saved views DB sürümü~~ (**KAPANDI — K-56 ile DB v2'ye taşındı**), platform service-accounts ölü arama kutusu, GET `findAll`/`search` servis dallanmasının birleştirilmesi.

### K-56
**Advanced Table Features — Query Inspector, hafif sanallaştırma, DB-backed saved views**
- **Bağlam:** Üç özellik tek planda toplandı: (1) dev-mode'da aktif sorgu gözlemi (kod tabanında timing/interceptor altyapısı yoktu), (2) büyük listelerde DOM yükü (tüm satırlar render), (3) saved views localStorage v1 (K-55 F7) — tarayıcı-yerel, cross-device değil; K-55 açık takibiydi ("tenant V6 migration onayı ister").
- **Karar:** (1) `QueryInspector` **salt-okunur** TanStack `QueryClient` cache event'leri üzerinden (`apiClient`'a dokunulmaz); her iki shell'de `import.meta.env.DEV ? lazy : null` (prod bundle'da tree-shake kanıtlı); provider'sız ortamda no-op. (2) Sıfır-bağımlılıklı `useVirtualList` saf pencere matematiği + DataTable'a `virtualized`/`rowHeight`/`scrollHeight`: **dahili sabit yükseklik scroll container** (kullanıcı kararı; sayfa-scroll sanallaştırma reddedildi), yalnız table view mode, satır yüksekliği tr'de zorlanır (math↔DOM birebir), sticky thead, spacer satırlar, `rowHeight` defaultu density'den (33/49/57), sayfa değişiminde pencere başa sarılır, viewport `clientHeight` (jsdom fallback `scrollHeight`). (3) Saved views **DB v2**: tenant **V6** — `t_saved_views` (`state` JSONB→String, expression unique `(user_id, storage_key, LOWER(name))` = v1 replace semantiği; FK→`t_users` CASCADE; `GeneratedIdAuditEntity` deseni); snapshot v2 opsiyonel `prefs` bloğu (hiddenColumns + density; columnOrder bilinçli dışlandı); apply **efemer** (localStorage'a yazılmaz); **sessiz v1→DB migrasyonu** (DB boş + v1 satır varsa POST, başarıda legacy key silinir). Yetkilendirme `iam:saved-view:read/write`; erişim kullanıcıya sıkı (`findByIdAndUserId` — yabancı id = 404), principalsız çağrı fail-closed.
- **Durum:** UYGULANDI (2026-09-06). Saved views izolasyonu (kullanıcı-arası + tenant-arası) gerçek PG'de `SavedViewIT` ile kilitli.
- **Etki:** K-55'in "saved views DB sürümü" açık takibi KAPANDI; saved views cross-device. Yeni liste sayfaları `SavedViewsMenu` (+ `onApplyPrefs`) ile bağlanabilir (tek üretim tüketicisi bugün `RequestLogsPage`). Sticky header, tablo modunda sanallaştırmayla geldi (kapsayıcı yeniden yapısı K-55 takibini kısmen kapattı). Sanallaştırma canlı: `/demo/datatable` bölüm 12.

### K-57
**E2E Playwright — prod-like jar topolojisi + SPA serving düzeltmesi**
- **Bağlam:** Kritik kullanıcı yolları (signup→verify→login, session, password reset, modül CRUD) hiç E2E testiyle korunmuyordu; Vitest/RTL bileşen düzeyinde kalıyordu. Tek-jar topolojisi (backend + gömülü SPA `:8080`) hiç dağıtılmamıştı ve **bug barındırıyordu**: `SecurityConfig` `anyRequest().authenticated()` `GET /`, `/login`, `/verify-tenant`'ı 401'liyordu + SPA fallback yoktu (eşleşmeyen yollar 404) — mail'deki doğrulama linkine tıklayan kullanıcı uygulamaya ulaşamıyordu.
- **Karar:** (1) **Topology: prod-like jar** (`backend/target/forgesys-backend.jar`, Vite dev server değil — kullanıcı kararı; gap'i ve gerçek prod deneyimini yakalar). (2) **Phase 1 SPA fix:** `WebMvcConfig`'de `PathResourceResolver` fallback — statik eşleşme yoksa `index.html`; `/api/`, `/actuator/`, `/v3/`, `swagger-ui` yollarında resolver **null** döner → `NoResourceFoundException` JSON 404 semantiği korunur; `SecurityConfig`'de predicate tabanlı permitAll (yalnız GET/HEAD + non-API prefix — blanket `/**` değil). (3) **Mail doğrulaması Mailpit REST ile black-box** (uygulamada test hook'u yok): `GET /api/v1/messages` alıcıya göre client-side filtre + `/api/v1/message/{id}` gövdesinden link regex. (4) **Spec başına tenant provisioning** (`e2e-<epoch>-<rand>` subdomain; register→Mailpit→sync verify) — paralel-güvenli, tekrar koşum çakışmaz. (5) **CI `e2e` job'ı required gate** — `changes.e2e = backend || frontend`; full reactor `package -DskipTests` (jar SPA gömmez `-pl backend -am` yetmez) + `docker compose up -d db redis mailpit` + `npx playwright install --with-deps chromium`. (6) `vitest.config.ts`'ye explicit `include: ['src/test/**']` ZORUNLU (default glob `e2e/*.spec.ts`'yi toplardı).
- **Kullanıcı kararları:** prod-like jar topolojisi (Vite dev server reddedildi); kapsam core 4 akış (platform login/impersonation spec bilinçli dışarıda); CI'da required PR gate; negatif auth testleri throwaway tenant'ta (lockout tuzağı: 5 hatalı giriş/15 dk hesabı kilitler).
- **Durum:** UYGULANDI (2026-09-06); CI `e2e` job'ı required gate.
- **K-57 amend (2026-11-29) — izole E2E veritabanı:** yerel koşumlar dev veritabanını paylaşıyor ve spec başına açılan tenant'ları silmiyordu (109 test tenant'ı birikmişti; `reuseExistingServer` ayrıca `:8080`'deki dev sunucusunu yeniden kullanabiliyordu). Artık `e2e/support/start-server.mjs` her koşumda `forgesys_e2e`'yi silip yeniden kurar ve jar'ı `:8090`'da başlatır (`reuseExistingServer: false`) — CI'daki temiz başlangıcın aynısı; dev veritabanı E2E'den etkilenmez (iki ardışık koşumda doğrulandı).
- **Etki:** Verify link'i **bare host**'ta gelir (`{sub}` henüz ACTIVE değilken subdomain çözümlenemez — bilinçli); login sonrası subdomain host'u `Chromium` `*.localhost` → 127.0.0.1 çözümlemesiyle hosts-file'sız çalışır. FE `TextField`'ler for/id ilişkisiz → spec'ler placeholder/role ile seçer. `npm run e2e` önkoşulları README Build Komutları'nda; CI doğrulaması ilk push'ta. Kapsam dışı bilinçli: visual regression, mobile viewport, platform login/impersonation, cross-tenant senaryoları (`CrossTenantIsolationTest` kapsar).

### K-58
**CRUD yüzey kuralı — entity create/edit/view = sayfa; modal yalnızca listelenen istisnalar**
- **Bağlam:** Ekranlar üç farklı edit desenine bölünmüştü: users/notes sayfa-tabanlı, IAM geri kalanı (roles/groups/permissions) kısmen modal, projects/tasks/custom-apps/platform tamamen modal. Bu tutarsızlık hem UX hem geliştirici referansı açısından standardı kırıyordu. Endüstri hizalaması: Carbon (IBM) Modal Usage — modaller kısa/seyrek görevler içindir, tekrarlı işler ana sayfada, karmaşık akışlar tam sayfa; Ant Design — modal = sayfa geçişi olmadan hızlı etkileşim.
- **Karar:** (1) **Entity create/edit/view = SAYFA**: liste + `/new` + `/:id` aynı detail bileşenini çizer (`isCreate = !id`); edit sayfa-içi mod (draft `startEdit`'te BİR KEZ tohumlanır — refetch effect'ten asla; diff/sequential save; users deseni). (2) **Modal yalnızca:** yıkıcı onaylar (`ConfirmDialog`) · tek amaçlı hızlı yardımcılar (AssignRoles/Groups, ResetPassword, şirket status/plan değişimi, RawKey gösterimi) · kanban hızlı task create (kart tıklaması task sayfasına gider) · seyrek konfigürasyon formları (custom-app property/view) · request-logs Drawer inspector — istisna listesi KAPALI; yenisi DECISIONS kaydı olmadan eklenmez. (3) Kural `frontend/AGENTS.md`'de + `demo/patterns` canlı dokümantasyonunda öğretilir.
- **Kullanıcı kararları:** kapsam IAM+projects+tasks+custom-apps+platform; task edit tam sayfa (overlay değil); record da sayfaya taşındı; küçük yardımcı işlemler modal kalır; kanban quick-create + property/view + Drawer dokümante istisna.
- **Durum:** UYGULANDI (2026-09-06).
- **Etki:** Tüm entity ekranları tek desende; yeni ekran referansı `UserDetailPage` + `DetailPagePatternDemo`. Silinen modallar: `EditRoleModal`, `EditGroupModal`, `CustomAppFormModal`, `RecordFormModal`, `CreateProjectModal`, `PermissionFormModal`, `CreateServiceAccountModal`, `AssignPermissionsModal`, `AssignGroupRolesModal`. Kullanılmayan i18n anahtarları (`*.newTitle`, `*.editing` vb.) budandı. ~~Açık takip: e2e koşumu (jar rebuild gerekli).~~ Kapandı (2026-11-28): kök neden reactor sırasıydı (frontend backend'den SONRA build ediliyor → jar bir önceki SPA'yı gömüyordu); modül sırası düzeltildi, e2e 5/5.

### K-59
**Tenant çözümleme önbelleği (subdomain → schema, kısa TTL)**
- **Bağlam:** `TenantFilter` her tenant isteğinde `public.t_companies`'e bir sorgu atıyordu (ölçüm: 10 istek = 10 sorgu). Schema-per-tenant modelinde her istek zaten tenant şemasına gidiyor; çözümleme maliyeti istek başına sabit ek yüktü.
- **Karar:** `tenant/TenantResolutionCache` — in-process `ConcurrentHashMap`, TTL `forgesys.multi-tenancy.resolution-cache-ttl` (default 30s, `TENANT_RESOLUTION_CACHE_TTL`; `0s` kapatır). (1) **Yalnız pozitif** sonuç (ACTIVE şirket) önbelleğe girer — bilinmeyen/aktif olmayan subdomain her seferinde DB'ye gider; rastgele host'lar haritayı büyütemez. (2) Anahtar = DB sorgusuna giden değerin aynısı (eşleme semantiği değişmez). (3) `PlatformCompanyService.updateStatus` **commit SONRASI** evict eder (commit öncesi evict, eşzamanlı isteğin eski ACTIVE satırla yeniden doldurmasına izin verirdi). Şirket subdomain/schema'sı oluşturma sonrası değişmez, silme yolu yok → tek invalidation noktası. Yeni dependency yok (Caffeine/Redis değil).
- **Kullanıcı kararı:** diğer instance'larda askıya alma gecikmesi en fazla 30 sn kabul (prod şu an tek container — aynı instance'ta anında).
- **Durum:** UYGULANDI (2026-11-28). Ölçüm: 10 istek → 1 sorgu. Test profili `0s` (testler status'u repository üzerinden değiştirir, servis evict'ini atlar); önbellek `TenantResolutionCacheTest` (TTL, negatif-yok, anahtar izolasyonu, commit-sonrası evict) + `PlatformCompanyServiceTest` (evict çağrısı) ile kilitli. Çoklu instance'a geçilirse: Redis pub/sub invalidation değerlendirilir (o zamana kadar TTL sınırı yeterli).

### K-60
**`frontend/package-lock.json` commit'lenir; her yerde `npm ci`**
- **Bağlam:** Eski politika lock dosyası tutmuyordu (`.npmrc: package-lock=false`, gerekçe: native optional paketler kurulumu yapan işletim sistemine göre seçilsin — npm/cli#4828 sınıfı "Mac'te üretilen lock Linux binding'ini içermiyor" sorunu). `save-exact` yalnız ~25 doğrudan bağımlılığı sabitliyordu; ~290 dolaylı bağımlılık her kurulumda yüzüyordu. Kanıt (2026-11-28): yerelde `undici` 8.10, temiz kurulumda 8.14 — CI/Docker/yerel farklı ağaçla build alıyordu (tekrarlanamaz build + tedarik zinciri saldırılarına açık pencere).
- **Karar:** Lock commit'lenir (`lockfileVersion 3`); yerel, CI (frontend + e2e), Maven (`frontend-maven-plugin` → `ci`) ve Docker `npm ci` kullanır. CI'da manuel `~/.npm` cache'i yerine `setup-node` `cache: npm` (lock'a bağlı). Kökteki `.npmrc` `package-lock=false` kalır (kökte `package.json` yok — başıboş lock'u önler); `.gitignore` yalnız kök lock'u ve yarn/pnpm'i yok sayar. Bağımlılık ekleme/güncelleme = `npm install <paket>@<sürüm>` + `package.json` VE lock commit'i.
- **Doğrulama (gerekçenin artık geçerli olmadığının kanıtı):** npm 11.17 ile macOS'ta üretilen lock tüm platform binding'lerini içeriyor (rolldown/lightningcss/oxlint/tailwind-oxide; glibc + musl). Aynı lock ile `linux/amd64` glibc (CI eşdeğeri) ve Alpine/musl (Docker build eşdeğeri) container'larda `npm ci` + build + lint (0 hata) + 406 test yeşil; her biri doğru binding'i kurdu (`x64-gnu` / `x64-musl`).
- **Durum:** UYGULANDI (2026-11-28). Güncellemeler `.github/dependabot.yml` ile haftalık PR olarak gelir (npm/maven/actions/docker; minor+patch gruplu, major tekil; BOM'a bağlı `lombok`/`hibernate-jpamodelgen` ve Node 24/Java 21 major'ları hariç).

### K-61
**JSONB bağlama: global `stringtype=unspecified` yerine alan bazlı `@JdbcTypeCode(SqlTypes.JSON)`** (dondurulmuş #17 amend)
- **Bağlam:** #17 JSONB'yi düz `String` alan olarak eşliyordu; Hibernate bunu `varchar` bağladığı için PG reddediyordu ve çözüm JDBC URL'inde `?stringtype=unspecified` idi. Bu bayrak 8 JSONB alanını değil **tüm** String parametrelerini tipsiz gönderiyordu (overload'lu fonksiyonlarda "could not determine data type" sürprizi), prod URL'inde unutulması audit yazımlarını kırıyordu (yaml'da "REQUIRED" uyarısı) ve 3 gated IT'de ayrıca tekrarlanıyordu.
- **Karar:** 8 JSONB alanı (`AuditLog` ×3, `RequestLog`, `CustomAppProperty`, `CustomAppView`, `CustomAppRecordValue`, `SavedView`) `@JdbcTypeCode(SqlTypes.JSON)` taşır; Java tipi `String` kalır (değer olduğu gibi geçer), hypersistence-utils yine yok — #17'nin amacı korunur, yalnız bağlama mekanizması netleşir. Bayrak dev URL'inden, `.env.example`'dan ve IT'lerden kaldırıldı; mevcut prod env URL'inde kalması zararsız. Native SQL (`CustomAppRecordSearchExecutor`) zaten açık `CAST(? AS jsonb/numeric)` kullanıyordu; `GroupRepository` parametresi UUID.
- **Doğrulama:** 6 gated IT (gerçek PG + Redis) bayraksız 20/20 yeşil; negatif kontrol — `SavedView`'den anotasyon kaldırılınca `SavedViewIT` tam olarak `column "state" is of type jsonb but expression is of type character varying` ile kırılıyor (testler bağlamayı gerçekten kapsıyor). Hibernate 7.4 Jackson 3 format mapper'ını (`Jackson3JsonFormatMapper`) kendisi buluyor.
- **Kural:** Yeni JSONB alanı = `String` + `columnDefinition = "jsonb"` + `@JdbcTypeCode(SqlTypes.JSON)` (üçü birlikte).
- **Durum:** UYGULANDI (2026-11-28).

### K-62
**Gateway = Traefik (compose içinde), wildcard TLS Cloudflare DNS-01; uygulama yalnız gateway arkasında**
- **Bağlam:** Prod compose uygulamayı düz HTTP `8080`'den yayınlıyordu, cookie'ler `Secure` (RISK-24) → HTTPS olmadan login yok; TLS hiçbir yerde sonlanmıyordu (K-18/K-33 Nginx planı ertelenmişti). Ek güvenlik bulgusu: `RequestMetadataFilter` `X-Forwarded-For`'un ilk değerine koşulsuz güveniyor; uygulama doğrudan yayınlanınca istek başına sahte IP ile IP rate-limit'i atlanabilir ve audit IP'leri sahtelenebilirdi. Sıkıştırma/cache/rate-limit uygulamada olduğundan (update-optimize 2.5a) gateway'in tek zorunlu işi TLS + HTTP→HTTPS yönlendirmesi.
- **Karar:** (1) **Traefik** (sabit sürüm) prod compose'un parçası; yalnız o `80/443` yayınlar, uygulama yayınlanmaz. (2) Wildcard `BASE_DOMAIN` + `*.BASE_DOMAIN` sertifikası Let's Encrypt **DNS-01** ile (HTTP-01 wildcard vermez) — sağlayıcı **Cloudflare** (`CF_DNS_API_TOKEN`; Cloudflare yalnız DNS, proxy değil). (3) **File provider** (statik router → `app:8080`) — Docker soketi mount edilmez. (4) Traefik güvenilmeyen `X-Forwarded-*`'ı silip gerçeğini yazar; uygulama `server.request.header.forwarded.strategy=web-server` (Tomcat RemoteIpValve) ile istemci IP'sini ve `https` şemasını okur → IP spoof kapanır, `isSecure()` doğru (HSTS gerçekten gönderilir). (5) Nginx/certbot/reload-hook yolu (K-33) iptal: Traefik sertifikayı kendisi alır/yeniler.
- **Alternatifler:** Caddy (wildcard DNS-01 için eklentili özel imaj gerekir; tenant başına on-demand sertifika Let's Encrypt haftalık limitine takılabilir), Nginx (en çok parça), harici LB/Cloudflare proxy (ücretsiz plan iki seviyeli wildcard'ı kapsamaz).
- **Kullanıcı kararları:** Traefik; DNS Cloudflare; imaj sunucuda build edilir (GHCR pull değil).
- **Sınır:** Aynı sunucuda başka projeler 80/443 isterse Traefik kendi compose'una alınıp paylaşılır (o zaman Docker provider + external network) — bugün tek proje varsayımı.
- **Ek bulgu + düzeltme (prod doğrulamasında):** Doğrulama sayfasının "Sign in as admin" butonu ve ana domain login'i tenant'ı `X-Tenant-ID` ile gönderiyordu (backend bunu yalnız dev'de kabul eder) → prod'da yeni şirketin admin'i giriş yapamıyordu; frontend ayrıca 3+ etiketli her host'un ilk etiketini tenant sanıyordu (`app.example.com` → "app"). Çözüm: public `GET /api/v1/auth/company/public-config` (`{baseDomain}`); login yanlış host'taysa `https://<tenant>.<baseDomain>/login?email=` adresine yönlendirir, verify sayfası doğrudan tenant login'ine gider, `tenantStore` yalnız `.localhost` sezgisini tutar.
- **Tek config:** operatör yalnız `.env`'deki 5 zorunlu alanı doldurur (domain, ACME e-postası, Cloudflare token, platform admin e-postası, SMTP); eksik alan `up`'ı adını yazarak durdurur. DB şifresi, pepper, JWT RSA çifti ve ilk platform admin şifresi `secrets-init` ile ilk açılışta `infra/secrets/`'a üretilir (asla üzerine yazılmaz/loglanmaz; uygulama Spring `configtree`, Postgres `POSTGRES_PASSWORD_FILE` ile okur). CI `compose` job'u: zorunlu alanlarla render + `secrets-init` idempotent.
- **Durum:** UYGULANDI (2026-11-29). Doğrulama: izole kopyada `up -d --build` tek komut → 6 servis sağlıklı; HTTPS üzerinden e2e 5/5; loglarda gizli değer yok; kalıcı JWT anahtarı; 301 → https; HSTS gönderiliyor; 8080 kapalı; sahte `X-Forwarded-For: 6.6.6.6` kaydedilmedi (gerçek IP yazıldı); yeniden deploy mevcut secrets'ı korudu. Gerçek Let's Encrypt (Cloudflare token + domain) ilk prod deploy'unda `ACME_CA_SERVER` staging ile denenmeli.
- **K-62 amend (2026-11-29) — gateway preflight:** gerçek Let's Encrypt/Cloudflare akışı ancak gerçek domain + token ile (deploy'da, önce `ACME_CA_SERVER` staging) doğrulanabilir; en olası hata (yanlış token / zone yetkisi) şimdi sertifika istenmeden yakalanır: one-shot `gateway-preflight` Cloudflare API'de token'ı doğrular ve `BASE_DOMAIN`'in zone'unu (üst etiketlere yürüyerek) arar; başarısızsa gateway başlamaz ve `up` açık mesajla durur. Token izinleri: Zone:Read + DNS:Edit. Yerel `localhost` atlanır. Gerçek API'ye karşı denendi: geçersiz token → net hata; yerel → atlama.
- **K-62 amend (2026-11-29) — yerel prod modu:** sunucuya çıkmadan önce aynı yığın yerelde: `docker compose --env-file local-prod.env up -d --build` (commit'li, gerçek secret içermez; `COMPOSE_PROJECT_NAME` + `COMPOSE_FILE` dosyanın içinde). Prod compose'a tek ekleme `STATE_DIR` (varsayılan `./infra` → sunucu render'ı birebir aynı); yerel mod `infra/local/` kullanır — önceki hali dev ile aynı `infra/data/postgres` ve `infra/logs`'u bağlayıp dev veritabanını bozardı. `docker-compose-local.yml` yalnız Mailpit ekler. CI, yerel modun hiçbir durumu `infra/local/` dışına yazmadığını doğrular. Doğrulama: tüm servisler sağlıklı, 301 → https, actuator dışarıda 404, E2E (`APP_E2E_URL=https://localhost`) 5/5, `down`/`up` sonrası veri + secret korundu, dev DB değişmedi.
- **K-62 amend 2 (2026-11-29) — yerel prod modu gerçek mail gönderir (kullanıcı kararı):** Mailpit overlay'i (`docker-compose-local.yml`) kaldırıldı; `MAIL_*` + `ALERT_EMAIL` commit edilmeyen `infra/local/mail.env`'den ikinci `--env-file` olarak gelir (repo public — hesap adı/şifre commit'lenmez). Sonuç: E2E artık yerel prod yığınına karşı koşmaz (Mailpit okur), yalnız kendi modunda. SMTP'ye port 465 desteği eklendi (`MAIL_SMTP_SSL`, app + Alertmanager); CI render adımı sahte `MAIL_HOST` verir. → İkinci env dosyası [K-65](#k-65) ile kaldırıldı (makine başına tek `.env`).
- **K-62 amend 3 (2026-11-29) — tek sistem adresi (kullanıcı kararı):** projenin kurucu/sistem posta kutusu `forgesys@aydn.dev`. Prod/yerel prod'da tek yerde durur: `.env`'deki `SYSTEM_EMAIL` (zorunlu, `.env.example` başlangıç değeri). `PLATFORM_ADMIN_EMAIL`, `ACME_EMAIL`, `ALERT_EMAIL`, `MAIL_FROM` ondan türer; her biri `.env`'de ayrı verilerek tek tek geçersiz kılınabilir (`ALERT_EMAIL=` boş = alarm maili kapalı). Prod'da başka adres = tek satır; compose sessiz bir varsayılana düşmez, `SYSTEM_EMAIL` yoksa `up` adını söyleyerek durur. Kod içi varsayılan (`application-dev.yaml`, `application.yaml`, `MailProperties`) yalnız IDE/test içindir — IDE `.env` okumaz; compose her zaman değeri açıkça geçirir. Gönderen adresi SMTP kimliğiyle eşleşmeli (`MAIL_USERNAME`, bkz. MAIL_RUNBOOK §4); `MAIL_HOST/USERNAME/PASSWORD` makineye özel kalır, commit'lenmez. CI render adımı türetmeyi doğrular.
- **K-62 amend 4 (2026-11-29) — kendi Traefik'ini kullanma (kullanıcı kararı):** sunucuda zaten Traefik var (aynı VPS, Docker, wildcard DNS-01). `gateway` + `gateway-preflight` `gateway` profiline alındı; `.env.example` varsayılanı `COMPOSE_PROFILES=gateway` (yerel prod ve Traefik'i olmayan operatör aynı kalır), kendi Traefik'ini kullanan makine bu satırı ve `CLOUDFLARE_DNS_API_TOKEN`'ı koymaz. Compose profili kapalı servislerin `:?` zorunluluklarını da doğruladığı için token zorunluluğu `gateway-preflight`'a taşındı (boşsa açık mesajla durur). App'e Docker-provider label'ları eklendi (`Host(BASE_DOMAIN) || HostRegexp(*.BASE_DOMAIN)`, readiness sağlık kontrolü, `TRAEFIK_ENTRYPOINT`/`TRAEFIK_CERTRESOLVER`); Traefik `forgesys_forgesys-net` ağına bağlanır, böylece uygulama `X-Forwarded-*` güvenini (yalnız iç ağ aralıkları) korur ve `8080/8081` hiçbir zaman host'a açılmaz. Catch-all `PathPrefix(/)` kuralı ortak Traefik'te başka siteleri yutacağı için host'a bağlı kural kullanılır. `BASE_DOMAIN` için ana alan yerine alt alan kullanılır (tek etiketli `*.example.com` sertifikası `acme.forgesys.example.com`'u kapsamaz): **prod varsayılanı `forgesys.aydn.dev`** (kullanıcı kararı; proje için ayrı alan adı alınana kadar), `.env.example`'da yazılı, `.env` ile değişir. **Yerelde doğrulandı (2026-11-29, Traefik v3.8.0 Docker provider, geçici container, self-signed):** apex ve `acme.<BASE_DOMAIN>` uygulamaya gider (200); `a.b.<BASE_DOMAIN>` ve yabancı host 404 (catch-all yok); app HSTS gönderir (Traefik'in `X-Forwarded-Proto`'suna güveniyor); `/actuator/*` dışarıdan 404; sahte `X-Forwarded-For` gerçek IP ile değişir; boş `TRAEFIK_CERTRESOLVER` label'ı hata/uyarı üretmez; yerleşik gateway modu (`gateway` profili) hâlâ 301 → https ve 200. **Kural:** wildcard kuralı (uzun kural = yüksek öncelik) `BASE_DOMAIN` altındaki her `<x>.<BASE_DOMAIN>` adını yakalar; o adın altına başka servis konmaz. **Doğrulanmadı:** gerçek DNS-01 sertifika alımı, kullanıcının Traefik sürümü/entrypoint adları, HTTP→HTTPS yönlendirme (kendi Traefik'inde); ilk deploy'da elle denenmeli.
- **K-62 amend 5 (2026-11-29) — platform admin şifre kurtarma komutu (kullanıcı kararı):** platform hesaplarının uygulama içi şifre değiştirmesi yok (yalnız tenant kullanıcılarında var) ve ilk şifre tek seferlik üretilir; hesap şifre dosyasından önce açılırsa (dev profilinin yer tutucu şifresi) dosyadaki şifre geçmez. **Seçilen:** küçük operatör komutu `infra/tools/reset-platform-admin.sh` (yeni şifreyi sorar / `--generate` / stdin). Şifreyi log'a yazmak (K-62 "loglanmaz" ihlali) ve `.env`'e koymak (yalnız ilk açılışta okunur) elendi; zorunlu-değiştirme bayrağı + endpoint + arayüz (Flyway migration gerektirir) ayrı iş olarak ertelendi. **Mekanizma:** betik şifreyi `infra/secrets/forgesys/bootstrap/platform-admin/password`'a yazar (dosya doğru kalır; stdin üzerinden, env/argüman yok), sonra tek seferlik `docker compose run --rm -e FORGESYS_BOOTSTRAP_PLATFORM_ADMIN_RESET=true app` çalıştırır: `PlatformAdminBootstrapRunner` (`Order(1)`) mevcut HUMAN admin'in şifresini aynı hasher/pepper ile değiştirir, hesabı açar + kilidini kaldırır, `tokenInvalidBefore` + refresh token'ları ile tüm oturumları kapatır, `platform_admin_password_reset` audit kaydı yazar ve JVM'i **diğer runner'lardan önce** sonlandırır (çalışan yığın etkilenmez, yeniden başlamaz). Min 12 karakter; kayıt yoksa/SERVICE hesabıysa reddeder (exit 1) ve betik eski dosyayı geri yazar. Test: `PlatformAdminBootstrapRunnerTest`. Şifre kimlik doğrulama davranışı değişmedi.
- **K-62 amend 6 (2026-11-29) — dev gerçek mail gönderir: şifre varsa SMTP, yoksa log (kullanıcı kararı):** dev'de `smtp` profilini seçtirmek gereksizdi. Gönderici seçimi `MailSenderSelection`: `prod` ve açık `smtp` profili her zaman SMTP; **`dev` yapılandırılmış bir mail şifresi varsa SMTP, yoksa `LogMailSender`** (şifresiz ortam — CI, yeni klon, canlı veri backend'i — gerçek mail atmaz); `test` hiçbir zaman gerçek mail atmaz. Şifre: kök `.env`'deki `MAIL_PASSWORD` — tek yer, Docker yığını ve Alertmanager aynı satırı okur. IDE'deki backend düz bir JVM'dir ve Compose'un `.env`'ini görmezdi (ilk denemede şifre `.env`'deydi ama mail log'a düştü); bu yüzden dev yaml `spring.config.import: optional:file:.env[.properties]` ile dosyayı kendisi okur (`DevMailDefaultsTest` kanıtlar). `.env` orada `.properties` olarak okunur: düz `ANAHTAR=değer`, tırnak değere dahil olur, `\` kaçıştır — böyle karakterli şifre için yol `infra/secrets/spring/mail/password` (configtree → `spring.mail.password`, `.env`'i geçer); ortam değişkeni ikisini de ezer. Yan etki: `.env` dev backend'in de yapılandırma kaynağı oldu (`BASE_DOMAIN`, `MAIL_*` dev yaml yer tutucularıyla aynı adı taşır; geliştirici makinesinde `BASE_DOMAIN=localhost`, K-66). Varsayılanlar `application-dev.yaml`'da (`application-smtp.yaml` silindi): `mail.aydn.dev:465`, `ssl=true`, `starttls=false`, `auth=true`, kullanıcı `forgesys@aydn.dev` (K-62 amend 3 sistem adresi; Stalwart `MAIL_FROM` = giriş adresi ister). Şifre ASLA commit'lenmez (repo public; amend 2'deki "hesap adı commit'lenmez" kararı, kullanıcı adı sistem adresi olarak zaten varsayılan olduğundan güncellendi). **Güvenlik:** `infra/tools/live-backend.sh` boş `SPRING_MAIL_PASSWORD` verir (env dosyayı ezer) → canlı veriyle debug'da yerel şifre dosyası gerçek kullanıcılara mail attıramaz. Başlangıç log'u: `Mail: real SMTP via host:port` ya da `Mail: LOG ONLY (dev, no mail password)`. **E2E:** `frontend/e2e/support/start-server.mjs` `dev,smtp` + Mailpit değerlerini açıkça verir (açık `smtp` profili şifre istemez; geliştiricinin kabuğundaki `MAIL_*` E2E'yi yöneltemez). Testler: `MailSenderProfileSelectionTest` (şifresiz/boş/şifreli dev, `dev,smtp`, prod, test, test+şifre), `DevMailDefaultsTest`. K-53'ün `@Profile("dev & !smtp")` kuralı bununla değişti. Dikkat: `mail.aydn.dev` şu an özel (Tailscale/CGNAT) bir adrese çözülüyor; makine o ağda değilse gönderim bağlanamaz.
- **K-66 amend (2026-11-29) — günlük dev komutu Mailpit'siz (kullanıcı kararı):** gerçek SMTP (`mail.aydn.dev`) varken dev'de Mailpit işe yaramıyor; `docker compose up -d db redis` (`DockerUp`, README, AGENTS.md) artık Mailpit açmaz. Mailpit servisi `dev` profilinde kalır — yalnız E2E (Playwright okur) ve CI için, `docker compose up -d mailpit` ya da `.env`'de `COMPOSE_PROFILES=dev` ile.


### K-63
**Prod izleme: Prometheus + Alertmanager (compose içinde), alarm kuralları kod ve test**
- **Bağlam:** Uygulama Prometheus metriklerini yayınlıyordu (K-43) ama prod yapısında toplayan/alarm üreten yoktu — RISK-37'nin tenant açılış hatası metriği dahil hiçbir sinyal kimseye ulaşmıyordu.
- **Karar:** (1) `prom/prometheus` (15 gün saklama) `app:8081/actuator/prometheus`'u toplar; `prom/alertmanager` uygulamanın SMTP ayarlarıyla `ALERT_EMAIL`'e yazar (boşsa alarmlar yalnız arayüzde). İkisi de iç ağda; arayüzler yalnız `127.0.0.1`'e bağlı (SSH tüneli). (2) Kurallar (`infra/monitoring/alert-rules.yml`): `ForgeSysAppDown` (2 dk scrape yok), `ForgeSysTenantStartupFailed` (adım bazında > 0), `ForgeSysHighServerErrorRate` (API isteklerinin %5'i 10 dk 5xx; `/actuator` hariç). (3) Kurallar **birim testli** (`promtool test rules` — her alarmın tetiklendiği ve tetiklenmemesi gereken durumda sessiz kaldığı; `/actuator` hariç tutması negatif kontrolle doğrulandı). Alertmanager config'i env'den üretilir; SMTP şifresi YAML'a değil dosyaya (`smtp_auth_password_file`). CI `compose` job'u: promtool config + kural testleri + amtool (iki mod).
- **Doğrulama:** prod kopyasında 10 servis sağlıklı, Prometheus hedefleri `up`, 3 kural yüklü; bir tenant'ın V7 checksum'ı bozuldu (K-36 ihlali taklidi) → özet log `1 of 15 tenant(s) FAILED` → metrik 1 → **73 sn'de `[FIRING:1] ForgeSysTenantStartupFailed migration` maili** (Mailpit) → onarım sonrası metrik 0, alarm kapandı.
- **Durum:** UYGULANDI (2026-11-29).


### K-64
**Bilinmeyen/pasif subdomain = kullanıcısı olmayan tenant (tenant enumeration yok)**
- **Bağlam:** `TenantFilter`, ACTIVE olmayan veya hiç olmayan subdomain'e her istekte `400 tenant_not_found` dönüyordu — `/login` sayfası bile ham JSON'du ve tek istekle "bu şirket var mı?" sorusu cevaplanabiliyordu (askıya alınmış şirketler dahil).
- **Karar:** Filtre bu durumda 400 dönmez; isteği tenant'sız sürdürür ve `TenantFilter.UNRESOLVED_SUBDOMAIN_ATTRIBUTE` işaretini koyar. SPA normal yüklenir. Anonim tenant uçları, gerçek tenant'ta "böyle kullanıcı/token yok" ne dönüyorsa onu döner: login → `401 auth_bad_credentials` (bcrypt maliyeti dahil), forgot-password → aynı 200, verify-email/reset-password → `400 user_token_invalid`; refresh/platform-switch/korumalı uçlar zaten aynı yanıtı veriyordu. Kontrol `AuthController`'da, `@Valid` SONRASI (bozuk girdi de aynı görünsün) — tenant doğrulaması değil, filtrenin kararına göre yanıt şekli. Rate-limit kovası bilinmeyen subdomain başına ayrı (`unresolved:<sub>`): ortak `public` kovası bir kez boşaltılınca her tenant-olmayan host 429 verirdi.
- **Operatör sinyali:** Tek tip yanıt denemeyi çağırandan gizler, bizden değil. Bilinmeyen subdomain'e gelen her `/api/` çağrısı bir WARN log satırı (`Request on unresolved tenant subdomain: subdomain= endpoint= method= path= clientIp=`; e-posta/şifre yazılmaz, subdomain 63 karaktere kırpılır) ve `forgesys_tenant_unresolved_requests_total{endpoint=login|other}` sayacı üretir. SPA dosyaları sayılmaz (bir sayfa = çok dosya). Alarm `ForgeSysTenantProbeSpike`: 10 dk'da > 50 istek (K-63 kural seti, promtool testli). `t_login_history`/`t_request_logs` tenant şemasında olduğu için bu denemeler orada yoktur — bilinçli; platform denetim tablosuna yazmak saldırganın doldurabileceği bir tablo olurdu.
- **Kapsam dışı / bilinçli:** Dev-only `X-Tenant-ID` başlığı hâlâ net 400 verir. Kayıt akışı (`COMPANY_SUBDOMAIN_TAKEN`, öneri ucu) subdomain'in dolu olduğunu söylemek zorunda — oradaki sızıntı rate-limit ile sınırlı. Askıya alınmış şirketin kullanıcısı da "şifre yanlış" görür (durum sızdırılmaz; destek kanalı açıklar).
- **Doğrulama:** `UnknownTenantNoEnumerationTest` — olmayan ve SUSPENDED subdomain, gerçek tenant ile 8 istek tipinde (bozuk girdi dahil) status + gövde olarak birebir aynı; SPA rotası servis edilir. `RateLimitFilterTest` kova anahtarı; `TenantFilterProbeSignalTest` log + sayaç (SPA/gerçek tenant sayılmaz, uzun subdomain kırpılır).
- **Durum:** UYGULANDI (2026-11-29).


### K-65
**Çalışma modları: makine başına tek `.env`; yerel prod = prod (aynı dosya, komut, dizin düzeni) — kullanıcı kararı**
- **Bağlam:** Ayar dört ayrı yere dağılmıştı: prod `.env`, commit'li `local-prod.env`, gizli `infra/local/mail.env` ve iki `--env-file`'lı komut. Yerel prova prod'un ayar dosyasını hiç sınamıyordu; durumu ayrı bir köke (`infra/local/`, `STATE_DIR`) yazıyordu, çünkü dev aynı makinede `infra/data/postgres` ve `infra/logs`'u kullanıyordu. "local" kelimesi üç ayrı şeyi gösteriyordu; tek bir mail değişikliği ~15 dosyaya dokunuyordu. Config sunucusu/Vault bu ölçekte (tek uygulama, tek sunucu, tek operatör) çözdüğünden fazla sorun getirir — tetikleyiciler: 2+ sunucu → orkestratör config'i, çok kişili prod erişimi → secret yöneticisi.
- **Karar:** (1) Ayar girilen tek dosya her makinenin kökteki `.env`'i: sunucuda prod değerleri, geliştirici makinesinde yerel prod değerleri (`.env.example` sonundaki LOCAL PROD bloğu: `BASE_DOMAIN=localhost`, sahte ACME/Cloudflare). dev, e2e ve test dosya istemez. (2) Yerel prod ile prod arasında yapısal fark yok: aynı compose dosyası, aynı komut (`docker compose -f docker-compose-prod.yml up -d --build --wait`), aynı `infra/` düzeni. `local-prod.env`, `infra/local/mail.env`, `infra/local/` ve `STATE_DIR` kaldırıldı. (3) Çakışmayı dev çözer: dev Postgres'i Docker volume'ünde (`forgesys_postgres-data`, Redis zaten öyleydi), dev logları yalnız konsolda (`LOGGING_FILE_PATH` ile isteğe bağlı dosya); dev compose sabit değerli — Compose kök `.env`'i otomatik okuduğu için hiçbir değişkeni oradan almaz. Proje adları sabit (`forgesys` dev, `forgesys-prod`). `.env`'e `COMPOSE_*` yazılmaz. (4) Sunucunun `.env`'i sunucuda kalır, yedeği parola yöneticisinde. (5) Mod tablosu tek yerde: README → Çalışma modları.
- **Sonuç:** Kaçınılmaz fark yalnız `.env` değerleri (localhost'a gerçek sertifika alınamaz → self-signed). Yerel prod hâlâ gerçek mail gönderir; E2E kendi modunda (Mailpit). Sunucuda proje adı dizin adı yerine `forgesys-prod` (ilk deploy öncesi — taşıma yok). Mevcut dev veritabanı volume'e, yerel prod durumu `infra/local/`'dan `infra/`'ya kopyalanarak taşındı.
- **Doğrulama:** Dev DB volume'den açıldı (veriler tam); CI `compose` job'u dev compose'un `infra/`'ya bağlanmadığını ve `.env` değerlerinden etkilenmediğini kontrol eder.
- **Durum:** UYGULANDI (2026-11-29).
- **→ K-66 (2026-11-29):** (3) maddesi (dev'in ayrı yığını, Docker volume'ü ve konsol logu) K-66 ile kaldırıldı — tek `.env` ve yerel prod = prod kararları geçerli.

### K-66
**Tek Docker yığını, her şey `infra/` altında; dev modları karıştırılabilir — kullanıcı kararı**
- **Bağlam:** K-65 sonrası makinede iki yığın (dev + prod) ve iki veri seti vardı (dev Docker volume'ünde, yerel prod `infra/`'da); dev logları konsoldaydı. Kullanıcı her modun `infra/` kullanmasını ve parça parça çalışmayı istedi: her şey yerel; yalnız frontend (backend yerel Docker'da ya da sunucuda); yerel FE+BE ile canlı DB/Redis; yerel ve remote debug.
- **Karar:** (1) Tek `docker-compose.yml` (proje `forgesys`); eski dev compose silindi. Mailpit `profiles: [dev]` — sunucuda düz `up` onu başlatmaz, adıyla (`up -d db redis mailpit`) başlar; `down` için `--profile '*'` gerekir (bir `--profile` bayrağı `.env`'deki `COMPOSE_PROFILES`'ı ezer; `--profile dev` K-62 amend 4'ün `gateway` profilini açık bırakır). DB ve Redis `127.0.0.1:5432/6379` yayınlar (sunucuda dışarıya kapalı, SSH tüneliyle erişilir). (2) Makinede tek veri seti `infra/`: `dev` profili `optional:configtree:infra/secrets/` import eder → IDE backend'i yığının DB şifresini, pepper'ını ve JWT anahtarlarını kullanır; dev ile yerel prod aynı veriyi ve oturumları görür. Dev logu `infra/logs/dev.log`. (3) Yalnız frontend: Vite proxy hedefi `DEV_API_TARGET` (kök `.env` veya kabuk, yalnız dev sunucusu — build asla okumaz); hedef ayarlıyken Host/Origin hedefteki aynı tenant'a çevrilir, SPA tenant linkleri `localhost`'ta kalır. (4) Remote debug: `APP_JAVA_OPTS` → app `JAVA_TOOL_OPTIONS`, JDWP `127.0.0.1:5005`. (5) Canlıya tam bağlantı yalnız son çare (kullanıcı: "canlıdaki hatayı local ortamda bulamadığımızda"): `infra/tools/live-backend.sh` — `LIVE_SSH`, sunucu adını yazarak onay, SSH tüneli (`15432/16379`), DB şifresi + pepper SSH ile app konteynerinden yalnız belleğe, platform admin bootstrap kapalı, mail yalnız log, JDWP `:5006`, log `infra/logs/live.log`. Migration'lar ve yazmalar canlıya gider → deploy edilen commit'le çalıştırılır.
- **Sonuç:** Yeni klonda dev için de `.env` gerekir (Compose tüm dosyayı interpolate eder); DEVELOPER MACHINE bloğu sahte değerler + Mailpit seçeneği verir. Linux geliştirici makinesinde `infra/secrets` ve `infra/logs` konteyner UID'lerine ait → IDE backend'i okuyamaz (CI `chmod` eder; macOS/Windows etkilenmez). Bu makinedeki veri seti yerel prod verisi oldu; K-65 dev volume'ü (`forgesys_postgres-data`) yedek olarak bırakıldı.
- **Doğrulama:** `./mvnw clean install`; IDE gibi `dev` açılışı yığın DB'sinde (anahtarlar configtree'den, readiness UP); E2E 5/5 (jar), E2E 5/5 Vite proxy → `https://localhost` (prod profili); tüm yığın `up --wait` healthy; JDWP el sıkışması ayarlıyken var, ayarsızken yok; `live-backend.sh` sahte `ssh` ile yerel yığına karşı (tünel, secret'lar, bootstrap kapalı, Redis tünelden, kapatınca tünel kapanır). CI `compose`: Mailpit varsayılan serviste yok, yalnız gateway `127.0.0.1` dışına açık. Gerçek sunucu hedefleri (proxy, tünel) ilk deploy oturumunda.
- **Durum:** UYGULANDI (2026-11-29).

### K-67
**Platform konsolu kendi host'unda: `admin.<BASE_DOMAIN>`, kök seviyesinde rotalar — kullanıcı kararı**
- **Bağlam:** Süper admin konsolu `<BASE_DOMAIN>/platform/*` altında herkese açık kayıt/giriş sayfalarıyla aynı origin'deydi ve host düzeyinde ayrılamıyordu (örn. Traefik'te yalnız kendi ağından erişim). `SubdomainRules` yalnız biçim denetliyordu: bir tenant `admin` adını alabilirdi.
- **Karar:** (1) Konsol ve platform API'si prod'da **yalnız** `admin.<BASE_DOMAIN>`'de: `PlatformHostFilter` (`forgesys.multi-tenancy.platform-host-only`, prod'da `true`) başka host'ta `/api/v1/platform/**` için bilinmeyen rota ile aynı 404'ü verir (401/403 ile "burada platform girişi var" sızdırmaz); servis hesapları (`X-API-Key`) da bu host'u kullanır. (2) Frontend rotaları admin host'ta kök seviyesinde (`/login`, `/companies`, `/service-accounts`, `/audit-logs`, `/mail`); `isPlatformHost(hostname)` (`admin.` ile başlayan host) rota tablosunu ve oturum başlatmayı seçer; diğer host'larda `/platform/*` eski linkleri admin host'a yönlendirir. (3) Ayrılmış alt alanlar `SubdomainRules.RESERVED`: `admin, www, api, mail, app, static, assets` (`COMPANY_SUBDOMAIN_RESERVED`, kayıt + öneri). (4) Altyapı değişmez: `*.<BASE_DOMAIN>` DNS'i, wildcard sertifika ve Traefik kuralı `admin.`'i zaten kapsar; konsolu yalnız kendi ağından açmak isteğe bağlı bir Traefik router + `ipAllowList` (README).
- **Alternatifler:** `/platform/*`'ı her host'ta açık bırakıp `admin.`'i takma ad yapmak (güvenlik kazancı yok, elendi); `/platform/*` yollarını koruyup yalnız host'u eklemek (daha küçük iş, kullanıcı kök seviyesini seçti).
- **Sonuç:** Cookie'ler host-only (`Domain` yok) ve `Path=/api/v1/platform` kaldığı için cookie tarafında değişiklik yok. Sözleşme değişikliği (bilinçli): platform API'sini bare/tenant host'ta çağıran istemci 404 alır. Dev/IDE'de filtre kapalı (`localhost:8080` doğrudan). Yerelde konsol: `http://admin.localhost:3000/login` (dev), `https://admin.localhost/login` (yerel prod).
- **Doğrulama:** `PlatformHostFilterTest` (+ `…WiringTest`: `SecurityConfig` kaydı, sıra), reserved testleri, frontend `isPlatformHost`/`PlatformHostRedirect`/`bootstrapSessions`/`tenantStore` testleri; `./mvnw clean install` + `npm run lint && npm test`. **Doğrulanmadı:** gerçek Traefik'te `admin.` + `ipAllowList` örneği, tarayıcıda uçtan uca (kullanıcı adım adım deneyecek).
- **Durum:** UYGULANDI (2026-11-29), elle doğrulandı (2026-11-30): dev (`admin.localhost:3000`) ve yerel prod (`https://admin.localhost`, Docker + yığındaki gateway) — konsol girişi, `reset-platform-admin.sh` (şifre değişimi, eski oturumun düşmesi, `platform_admin_password_reset` denetim kaydı), Docker `app`'ten gerçek SMTP ile mail testi. Son kontrol: `./mvnw clean install` 865 test 0 hata, frontend lint 0 hata, `tsc` temiz, vitest 444/444. **Hâlâ doğrulanmadı:** eski `/platform/*` linkinin gerçek tarayıcıda admin host'a yönlenmesi, README'deki Traefik `ipAllowList` örneği, gerçek VPS'te DNS-01 wildcard sertifikası.

### K-68
**Kurulum adımları tek kalıpta: `init-<ad>` servisleri + `infra/init/<ad>.sh` — kullanıcı kararı**
- **Bağlam:** Yığında iki tek seferlik hazırlık konteyneri vardı (`data-init`: klasör sahiplikleri, `secrets-init`: şifre üretimi), her biri kendi tanımıyla. Kullanıcı sayıları artınca hepsini toplu yöneten bir yöntem istedi.
- **Karar:** (1) Compose'da ortak şablon `x-init` (alpine, `restart: "no"`, `no-new-privileges`, yalnız `CHOWN`/`DAC_OVERRIDE`/`FOWNER`, `sh /init.sh`). (2) Her adım `init-<ad>` servisi (`<<: *init`): yalnız kendi scriptini (`infra/init/<ad>.sh` → `/init.sh`) ve dokunduğu klasörleri bağlar; kullanan servisler `depends_on: … service_completed_successfully`. (3) `data-init` → `init-data` (`infra/init/data.sh`), `secrets-init` → `init-secrets` (`infra/secrets-init/init-secrets.sh` → `infra/init/secrets.sh`, davranış aynı: her secret bir kez). Scriptler her `up`'ta koşar → idempotent olmak zorunda. Yeni adım tarifi: `infra/README.md`.
- **Alternatifler:** Tek `init` servisi + `init.d/` sırayla (listede tek satır, ama tek konteyner tüm veri + şifrelere birlikte erişir; adım sayısı artıp yetkiler aynılaşırsa yeniden bakılır). Compose `pre_start` (5.3+, adımlar listede görünmez): v5.5'te denendi, adım başına `cap_add` reddediliyor ve adım çıktısı `compose logs`'ta yok — olgunlaşınca her servisin hazırlığı kendi altına taşınabilir. Compose `jobs`: deneysel (5.8+, Engine eklentisi), servisten önce çalıştırmak için değil.
- **Sonuç:** Yeniden adlandırma eski `forgesys-data-init` / `forgesys-secrets-init` konteynerlerini sahipsiz bırakır (`up` uyarır) → her makinede bir kez `docker rm forgesys-data-init forgesys-secrets-init`. CI job adı ("Compose (prod config, secrets-init, monitoring)") zorunlu kontrol adı olabileceği için değiştirilmedi.
- **Durum:** UYGULANDI (2026-11-30).

---

## Risk Kayıtları (RISK-XX)

### RISK-3
**AuditorAware hardcoded "system"**
- **Durum:** ÇÖZÜLDÜ (RISK-33 ile). SecurityContext userId; signup/provisioning/startup `"system"` fallback (beklenen durum).

### RISK-10
**`@Async` thread'lerde TenantContext taşınmaz — AÇIK**
- **Bağlam:** `TenantContext` ThreadLocal; `@Async` yeni thread'de kaybolur.
- **Karar:** `TaskDecorator` (TenantContext + SecurityContext propagation) ilk async tüketici ortaya çıktığında eklenir. K-48 mail tüketici SENKRON geldi (in-request/afterCommit, aynı thread — decorator gerektirmedi); şu an `@Async`/`@EnableAsync` yok.

### RISK-13
**BCrypt strength**
- **Durum:** ÇÖZÜLDÜ. BCrypt(12); legacy strength-10 hash'ler self-describing olduğundan geçerli, lazy migrate.

### RISK-14
**oauth2-resource-server auto-config filter**
- **Durum:** ÇÖZÜLDÜ. Auto-config jwt filter AKTİF EDİLMEZ (`.oauth2ResourceServer()` çağrılmaz); custom `JwtAuthenticationFilter` (revoke kontrolleri için gerekli). Kilit (2026-11-28): `SecuritySmokeTest.chainUsesCustomJwtFilterNotTheResourceServerAutoFilter` — zincirde `BearerTokenAuthenticationFilter` olmamalı.

### RISK-15
**DateTimeProvider**
- **Durum:** ÇÖZÜLDÜ. Custom UTC `DateTimeProvider` (`MultiTenancyJpaConfig`).

### RISK-16
**Yeni tenant migration mevcut tenantlara uygulanmaz**
- **Durum:** ÇÖZÜLDÜ. `TenantMigrationRunner` startup'ta tüm şemalara migrate (per-tenant try/catch). Yeni tenant migration'ları `V2+` olarak düşer, runner otomatik uygular.

### RISK-17
**Soft-delete + UNIQUE çakışması**
- **Durum:** ÇÖZÜLDÜ. Pattern: `CREATE UNIQUE INDEX ... WHERE is_deleted = false` tüm soft-delete entity'lerde (tenant `V1__baseline.sql` içinde). Join tabloları + `GeneratedIdAuditEntity` normal UNIQUE.

### RISK-18
**`platform:*` permission'ları tüm tenantlara seed ediliyor**
- **Bağlam:** `RbacSeeder` Admin'e tüm katalogu verir; liste `platform:company:*` içerir → her tenant Admin'i teorik olarak platform endpoint'lerine yetkili (pratikte TenantFilter + public şema erişimi sınırlandırır — defense-in-depth açığı).
- **Karar:** `platform:*` yalnızca platform kimliklerine ait olacak; katalog `IAM_PERMISSIONS` + `PLATFORM_PERMISSIONS` olarak bölünür, tenant şemalarındaki mevcut `platform:*` satırları seeder tarafından temizlenir. [K-50](#k-50) Faz 3'te kapanır.
- **Durum:** ÇÖZÜLDÜ (K-50, 2026-08-26).

### RISK-19
**JWT tenant claim doğrulanmıyor (P0, cross-tenant escalation)**
- **Durum:** ÇÖZÜLDÜ. `JwtAuthenticationFilter` token `tenant` claim'i ile `TenantContext` eşleşmezse context temizler (→401); principal şemayı claim'den değil context'ten alır. Gerçek çapraz-tenant doğrulaması: `CrossTenantIsolationTest` (gated PG).

### RISK-20
**Cross-tenant isolation testi yok (P0)**
- **Durum:** ÇÖZÜLDÜ. Gated Testcontainers IT'ler (gerçek PG + Redis): `CrossTenantIsolationTest` + tüm `*IT` sınıfları (pattern seçimi) — varsayılan build Docker'sız, CI'da integration job'unda açık.

### RISK-21
**`tokenInvalidBefore` kontrol edilmiyor (P1)**
- **Durum:** ÇÖZÜLDÜ. Filter her authenticated request'te tek-kolon projection lookup; `iat < tokenInvalidBefore` → 401 (saniyeye floor — hızlı re-login korunur). Set noktaları: password change/reset, privilege-change revoke (Faz IAM 1), lockout, disable/delete.

### RISK-22
**Brute-force koruması yok (P1)**
- **Durum:** ÇÖZÜLDÜ. Login-scoped lockout (5 deneme/15dk, 423) + lock anında `tokenInvalidBefore`; kilitli hesap refresh de basamaz. Ek katman: app-level rate limiting (Redis token-bucket, `/auth/login` + `/auth/company/verify` + `/auth/refresh`); edge `limit_req` K-33.

### RISK-23
**Prod RSA key sessiz ephemeral (P1)**
- **Durum:** ÇÖZÜLDÜ. Prod profilinde key yoksa fail-fast (`IllegalStateException`).

### RISK-24
**Access cookie `Secure` değil (P1)**
- **Durum:** ÇÖZÜLDÜ. `application-prod.yaml` `jwt.cookie-secure: true`.

### RISK-25
**Token consumption race (P1)**
- **Durum:** ÇÖZÜLDÜ. `claimToken` conditional UPDATE (`SET usedAt WHERE token AND usedAt IS NULL`, 0 row → `TENANT_TOKEN_ALREADY_USED`) — H2+PG portable, PESSIMISTIC_WRITE tercih edildi.

### RISK-26
**Mid-tx TenantContext switch (P1)**
- **Durum:** ÇÖZÜLDÜ. `createAdminUser` `REQUIRES_NEW` + self-proxy; `setCurrentTenant` çağrıdan ÖNCE (resolver session açılışında okur). Gerçek PG'de doğrulandı.

### RISK-27
**N+1 (`findAll` profile/account) (P1)**
- **Durum:** ÇÖZÜLDÜ. EntityGraph setleri (liste + `findById`'lar) — user listesi K-49 Criteria DTO projection üzerinden (N+1 yapısal olarak yok).

### RISK-28
**TOCTOU uniqueness → 500 (P2)**
- **Durum:** ÇÖZÜLDÜ. `DataIntegrityViolationException` handler + constraint-name substring map → 400 `*_TAKEN`; bilinmeyen → `business_error`. Service `existsBy*` check'leri defense-in-depth olarak kalır.

### RISK-29
**Malformed param → 500 (P1)**
- **Durum:** ÇÖZÜLDÜ. `MethodArgumentTypeMismatchException` / `MissingServletRequestParameterException` / `ConstraintViolationException` → 400 `validation_error`.

### RISK-30
**Verification token plain-text + stale retention (P2)**
- **Bağlam:** `TenantVerificationToken.token` plain-text DB'de; unused token DB leak'inde replay edilebilir; expired/used token purge yok; `adminPasswordHash` consume sonrası kalıyor.
- **Karar:** Token hash-at-rest (SHA-256) + scheduled purge job + `adminPasswordHash` null'lama.
- **Durum:** ÇÖZÜLDÜ (2026-08-25). `public/V3__token_hash_at_rest.sql` backfill (bekleyen linkler digest-lookup ile çalışmaya devam; consumed satırlar da hash'lenir → yeniden sunulan token `TENANT_TOKEN_ALREADY_USED`) + `admin_password_hash DROP NOT NULL`. `TokenHasher` utility (refresh store'lardaki private kopyalar buna birleştirildi); `verifyAndProvision` admin user sonrası `adminPasswordHash`'i null'lar (rollback'te geri döner — DEBT-10 retry hash'i bulur). `TokenPurgeJob` günlük 03:00 UTC, retention default 7 gün. (V3, 2026-08-27 consolidation'da `public/V1__baseline.sql`'e absorbs edildi.)

### RISK-31
**K-21 HTTP test coverage (P1)**
- **Durum:** ÇÖZÜLDÜ. `AuthCompanyControllerTest` (register 202/contract/pattern, suggest-subdomain) + DELETE 401 testleri.

### RISK-32
**`updateStatus` state-machine'siz (P2)**
- **Durum:** ÇÖZÜLDÜ. `CompanyStatus.canTransitionTo` (ACTIVE→{SUSPENDED,TERMINATED}, SUSPENDED→{ACTIVE,TERMINATED}; PROVISIONING/TERMINATED terminal); geçersiz geçiş 400.

### RISK-33
**AuditorAware authenticated yazımlarda (P2)**
- **Durum:** ÇÖZÜLDÜ. SecurityContext userId + `"system"` fallback; RISK-3'ü kapatır.

### RISK-34
**SB4 deprecated starter POM'ları (P2)**
- **Bağlam:** SB4 modularizasyonu ile deprecated: `oauth2-resource-server`→`security-oauth2-resource-server`, `web`→`webmvc`, flyway için `spring-boot-starter-flyway`; ayrıca `HttpMessageConverters` deprecated (SB4).
- **Durum:** ÇÖZÜLDÜ (2026-11-28, SB 4.2.0 üzerinde). İki starter yenisiyle değişti (bağımlılık setleri birebir / üst küme — 4.2.0 POM'larında yalnız bu ikisi deprecated); flyway starter zaten kullanımda; kodda `HttpMessageConverters` kullanımı yok. RISK-14 davranışı testle kilitlendi.

### RISK-35
**Last-admin lockout (P0)**
- **Karar:** `LastAdminGuard` — self-delete koşulsuz 409 (`self_delete_forbidden`); post-mutation ≥1 enabled admin-capable user (admin-closure = `all_permissions` flag rolleri + `t_role_parents` aşağı-BFS). 11 write path'e wired; guard revoke'dan önce (reddedilen işlem Redis hasarı bırakmaz). Side-fix'ler: login `enabled` kontrolü (401 `auth_account_disabled`), disable/delete anında token revoke.
- **Durum:** ÇÖZÜLDÜ (2026-08-15).

### RISK-36
**RbacSeeder startup privilege escalation (P0)**
- **Karar:** Seeder startup'ta ASLA kullanıcı rol ataması yapmaz; Admin yalnızca provisioning sırasında explicit `assignAdminTo(user)` ile verilir. Yan düzeltmeler aynı sette: kilitli hesap refresh'te de bloklu (`isEffectivelyNonLocked`); `revoke` rotasyon zincirini (`rotatedTo`) takip ediyor (Redis + InMemory parite).
- **Durum:** ÇÖZÜLDÜ (2026-08-16 + 2026-08-23 Redis-outage seti). Redis kesinti davranışı bilinçli: rate-limit + blacklist fail-open; `rotate`→temiz 401; session list/revoke→boş/false; yalnız `issue` fail-closed → 503 `service_unavailable`. Bilinçli kalan: revoke zincir yürüyüşü Redis'te atomik değil (çoklu-instance çift-logout yarışı, sınırlı zarar).

### RISK-37
**Açılışta tenant başına işler O(tenant) ve hatayı yutar (P2) — KISMEN ÇÖZÜLDÜ (görünürlük + trafik kapısı; ölçek tetikleyicileri izleniyor)**
- **Bağlam:** Her açılışta `TenantMigrationRunner` (tenant Flyway), `ModuleSyncRunner` (modül migration/izin senkronu) ve `RbacSeeder` tüm tenant şemalarını sırayla dolaşır; tenant başına hata `log.error` ile yutulur, uygulama yine ayağa kalkar. Hangi tenant'ın geride kaldığını gösteren health/metric yok (`TenantMetrics` yalnız aktif tenant sayısını verir).
- **Ölçüm (2026-11-29, dev):** 104 aktif tenant, bekleyen migration yok → açılış 4,9 sn; tenant penceresi ~0,7 sn / 75 şema (≈10 ms/şema). Normal durumda maliyet düşük; risk iki yerde: (1) yeni bir tenant migration'ı geldiğinde açılış N × migration süresine çıkar (prod healthcheck `start_period` 60 sn), (2) hata yutulduğu için bir tenant sessizce eski şemada kalabilir.
- **Ek bulgu (2026-11-29, V7 uygulaması):** runner'lar `ApplicationRunner` olduğu için Tomcat **önce** istek kabul etmeye başlar, migration'lar sonra koşar; compose healthcheck'i (`/actuator/health`) ve Traefik (health check'siz file provider) bu sürede trafiği zaten uygulamaya yönlendirir → henüz migrate edilmemiş tenant'a gelen istek eski şemaya düşebilir. Ölçüm: 89 şemaya basit bir migration ≈2 sn (≈22 ms/şema). Readiness durumu (`/actuator/health/readiness`, prod'da probes açık) runner'lar bitince `ACCEPTING_TRAFFIC` olur — healthcheck ve Traefik buna bağlanırsa pencere kapanır.
- **Karar:** Şimdilik uygulama içi runner'lar kalır. Ayrı bir tek-seferlik `migrate` servisine (compose'da app'ten önce biten one-shot) geçiş tetikleyicileri: ① uzun bir tenant migration'ı açılışı `start_period`'a yaklaştırırsa, ② ikinci bir app instance'ı planlanırsa, ③ ~1000 tenant'a yaklaşılırsa. Bu geçişten önce yapılacak küçük adım: "son sürümde olmayan tenant" sayısını gösteren metric/health göstergesi (sessiz sapmayı görünür kılar).
- **Durum (2026-11-29):** (1) **Görünürlük:** runner'lar tenant başına hatayı yutmaya devam eder ama `TenantStartupStatus`'a yazar → Prometheus `forgesys.tenants.startup.failed{step=migration|module_sync|rbac_seed}` (> 0 = alarm) + adım başına tek satır özet log (`Tenant startup MIGRATION: 3 of 106 tenant(s) FAILED …`). Health bileşeni bilinçli eklenmedi: tek tenant hatası health'i DOWN yapıp tüm tenant'ları trafikten düşürürdü. (2) **Trafik kapısı:** prod readiness grubu `readinessState,db,redis`; compose healthcheck, Dockerfile HEALTHCHECK ve Traefik health check'i (`infra/gateway/dynamic.yml`) `/actuator/health/readiness`'e bağlı → runner'lar bitene kadar gateway `503` döner, istek uygulamaya ulaşmaz. Kanıt: `StartupReadinessTest` (runner sırasında REFUSING_TRAFFIC), prod yapısında açılış boyunca gateway `502 → 503 → 200` (hazır olmadan tek istek iletilmedi), HTTPS e2e 5/5. Alarm teslimi [K-63](#k-63) ile (e-posta; uçtan uca kanıtlandı). Ayrı `migrate` servisi tetikleyicileri yukarıda — hâlâ geçerli.

### RISK-38
**`SET search_path` oturum seviyesinde — PgBouncer transaction pooling ile tenant sızıntısı (P0 — gelecek koşullu)**
- **Bağlam:** `SchemaPerTenantConnectionProvider` bağlantı alınırken `SET search_path TO <tenant>, public` (oturum seviyesi, `SET LOCAL` değil) çalıştırır ve bırakırken sıfırlar; Hikari autocommit açık olduğundan `SET` kendi örtük transaction'ında koşar. Doğrudan Hikari → PostgreSQL bağlantısında bu güvenlidir (bağlantı = oturum).
- **Risk:** PgBouncer **transaction** modunda sunucu bağlantısı her transaction sonunda havuza döner: `SET` bir sunucu bağlantısında, sonraki sorgular başka birinde (başka tenant'ın `search_path`'iyle) koşabilir → **tenant'lar arası veri sızıntısı**. Statement modu da aynı.
- **Karar:** Araya bağlantı havuzlayıcı eklenirse yalnız **session** modu kullanılır. Transaction pooling gerçekten gerekirse önce bağlantı sağlayıcı değişir (ör. her transaction başında `SET LOCAL search_path` / şema-nitelikli SQL) ve `CrossTenantIsolationTest` o topolojide koşturulur. Bugün PgBouncer yok — risk yalnız topoloji değişirse doğar.

### RISK-39
**JVM diline bağlı büyük/küçük harf dönüşümü — Türkçe-I (P1, güvenlik) — ÇÖZÜLDÜ**
- **Bağlam:** Dil belirtilmeyen `toLowerCase()` JVM varsayılan dilini kullanır; `tr-TR`'de `I` → noktasız `ı`. Bulundu (2026-11-29, metrik etiketi `step="mıgratıon"` olarak yayınlanınca): `RequestBodyCaptureFilter` hassas alan maskelemesinde `"AUTHORIZATION"` → `"authorızatıon"` `authorization` kalıbına uymuyor → **değer request log'a açık yazılıyordu** (Türkçe dilli sunucuda); ayrıca `TenantFilter` host adı, `TenantProvisioningService` şema adı türetimi ve `TenantMetrics` etiketi. Testler surefire'ın İngilizce JVM dili sabitlemesi yüzünden görmüyordu.
- **Karar:** tüm durak noktaları `Locale.ROOT`; `SourceRulesTest` ana kodda dil belirtmeyen `toLowerCase()/toUpperCase()` (ve `::toLowerCase`) kullanımını build'de reddeder; `tr-TR` altında koşan regresyon testleri (`RequestBodyMaskingTest`, `TenantStartupFailureMetricTest`).
- **Durum:** ÇÖZÜLDÜ (2026-11-29) — maskeleme testi düzeltmeden önce kırmızı, sonra yeşil.

---

## Teknik Borç (DEBT-XX)

### DEBT-7
**`hashCode()` bug**
- **Durum:** ÇÖZÜLDÜ. ID-bazlı (`id == null ? identityHashCode : id.hashCode()`). **Konvansyon:** transient (pre-persist) entity'yi `HashSet`/`HashMap` anahtarı yapıp persist sonrası lookup güvenli değil (ID `null→UUID` flip).

### DEBT-10
**Provisioning transaction boundary**
- **Durum:** KISMEN ÇÖZÜLDÜ. `createPendingCompany` tam transactional; `verifyAndProvision`'da `CREATE SCHEMA` PostgreSQL implicit commit → DDL tx dışına kaçar. Recovery idempotency ile (`IF NOT EXISTS`, token `usedAt` guard). Tam transactional DDL PostgreSQL'de mümkün değil.

---

## ID Şeması

- **K-XX:** Mimari karar — stratejik yön.
- **RISK-XX:** Tanımlanmış risk — azaltıcı eylem gerekli.
- **DEBT-XX:** Teknik borç — bilinen eksiklik.

Yeni işler sonraki boş ID'yi alır. ID'ler değişmez. İptal edilen karar durumu "İptal" olarak güncellenir, silinmez.
