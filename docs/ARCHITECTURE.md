# Mimari

ForgeSys — modüler çok-kiracılı SaaS platformu: schema-per-tenant izolasyonu, UUID PK, soft-delete + optimistic locking, Spring Data auditing. Built-in modüller (`pm` Projects & Tasks, `apps` Custom App Builder, `notes`) + tenant custom app'leri. Bu doküman **mevcut sistemi** anlatır; kararların gerekçesi [`DECISIONS.md`](DECISIONS.md), kalan işler [`ROADMAP.md`](ROADMAP.md).

## Sistem Bileşenleri

```mermaid
flowchart LR
    B[Browser<br/>&lt;tenant&gt;.BASE_DOMAIN]
    subgraph Prod[docker-compose.yml]
        GW[Traefik<br/>:80 → :443, wildcard TLS]
        APP[Spring Boot + gömülü SPA<br/>:8080 · mgmt :8081]
        PG[(PostgreSQL 18<br/>public + tenant_* şemaları)]
        R[(Redis 8.2<br/>refresh token · jti blacklist · rate limit)]
        SI[init-secrets<br/>ilk açılışta bir kez]
        PROM[Prometheus<br/>127.0.0.1:9090]
        AM[Alertmanager<br/>127.0.0.1:9093]
    end
    B -- HTTPS --> GW --> APP
    APP --> PG
    APP --> R
    SI -. infra/secrets .-> APP
    SI -. DB şifresi .-> PG
    PROM -. scrape :8081 .-> APP
    PROM --> AM -- e-posta --> OPS[ALERT_EMAIL]
```

- **Prod ([K-62](DECISIONS.md#k-62)):** yalnız Traefik `80/443` yayınlar; `BASE_DOMAIN` + `*.BASE_DOMAIN` sertifikası Let's Encrypt DNS-01 (Cloudflare). Uygulama, DB, Redis ve management portu 8081 iç ağda. Tek operatör girdisi `.env`; gizli değerler `init-secrets` ile üretilir, uygulama Spring `configtree` ile okur. Tomcat `X-Forwarded-*`'ı yalnız Traefik'ten kabul eder (istemci IP + `https`). Traefik yalnız readiness UP iken yönlendirir (açılıştaki tenant migration'ları bitmeden `503` — [RISK-37](DECISIONS.md#risk-37)). Gateway, Cloudflare token'ı ön kontrolden geçmeden başlamaz. Prometheus + Alertmanager alarmları e-postayla bildirir ([K-63](DECISIONS.md#k-63)).
- **Tek yığın ([K-66](DECISIONS.md#k-66)):** sunucu ve geliştirici makinesi aynı `docker-compose.yml`, aynı komutlar ve aynı `infra/` düzeni; fark yalnız o makinenin `.env`'i. Geliştirici makinesinde tek veri seti: IDE backend'i (`dev`) yığının DB/Redis'ine (`127.0.0.1`) ve `infra/secrets/`'ına bağlanır; tüm yığın `https://localhost`'ta (yerel prod) aynı veriyi görür.
- **Dev:** Browser → Vite (`:3000`, `/api` proxy) → backend. Proxy hedefi `DEV_API_TARGET` (kök `.env`): yok = IDE backend'i `:8080`; `https://localhost` = yerel yığın; `https://<sunucu>` = canlı. Hedef ayarlıyken Host/Origin hedefteki aynı tenant'a çevrilir. Tenant'lar `<sub>.localhost:3000`.
- **Debug:** yığındaki app'e `APP_JAVA_OPTS` (JDWP `127.0.0.1:5005`, sunucuda SSH tüneliyle); son çare `infra/tools/live-backend.sh`: yerel backend sunucunun DB/Redis'ine SSH tüneliyle bağlanır (secret'lar yalnız bellekte, platform admin bootstrap kapalı, mail yalnız log). Mod tablosu: [README](../README.md#çalışma-modları).
- **CI:** backend (H2) · integration (Testcontainers PG + Redis) · frontend · e2e (prod-benzeri jar) · compose (yalnız zorunlu `.env` ile render, Mailpit yalnız `dev` profilinde, yalnız gateway dışa açık, `init-secrets` idempotent, alarm kuralı birim testleri, Alertmanager config) · develop/main push'unda GHCR imajı.

## HTTP Request Yaşam Döngüsü

Tenant bağlamlı bir isteğin (`/api/v1/...`) sistemden geçiş akışı. `/api/v1/auth/**`, `/api/v1/platform/**` ve `/actuator/**` yolları `TenantFilter.shouldNotFilter()` ile muaf tutulur (platform API'si prod'da ayrıca yalnız `admin.<BASE_DOMAIN>` host'unda yanıtlanır: `PlatformHostFilter`, K-67) — tenant bağlamı kurmaz (platform API tenant-agnostiktir; `/api/v1/auth/platform-switch` ise hedef tenant'ın subdomain host'unda koştuğu için bilinçli olarak NORMAL tenant akışında kalır, K-50).

```mermaid
sequenceDiagram
    participant B as Browser
    participant TF as TenantFilter
    participant CTX as TenantContext<br/>(ThreadLocal)
    participant DS as DispatcherServlet
    participant SVC as Service<br/>@Transactional
    participant H as Hibernate Session
    participant RES as TenantIdentifierResolver
    participant CP as SchemaPerTenantConnectionProvider
    participant DB as PostgreSQL

    B->>TF: GET /api/v1/users<br/>Host: acme.forgesys.app
    TF->>TF: extractSubdomain(Host) → "acme"
    TF->>DB: CompanyRepository.findBySubdomain("acme")<br/>(TenantResolutionCache miss only — 30s TTL, K-59)
    DB-->>TF: Company{schemaName: "tenant_acme"}
    TF->>CTX: setCurrentTenant("tenant_acme")
    TF->>DS: chain.doFilter()
    DS->>SVC: invoke()
    SVC->>H: open session
    H->>RES: resolveTenantIdentifier()
    RES->>CTX: getCurrentTenant()
    CTX-->>RES: "tenant_acme"
    RES-->>H: "tenant_acme"
    H->>CP: getConnection("tenant_acme")
    CP->>CP: validate ^[a-z0-9_]+$
    CP->>DB: SET search_path TO tenant_acme, public
    CP-->>H: Connection
    H->>DB: SELECT * FROM t_users ...
    DB-->>H: rows
    H-->>SVC: entities
    SVC-->>DS: response
    DS-->>TF: write response
    TF->>CTX: clear() in finally
    TF-->>B: 200 OK + JSON
```

**Kritik noktalar:**

- `TenantContext` bir `ThreadLocal<String>` — request thread boyunca yaşar, `finally` bloğunda **mutlaka** clear edilmeli (thread pool reuse nedeniyle).
- `SchemaPerTenantConnectionProvider.getConnection` her connection alımında `SET search_path TO <tenant>, public` çalıştırır; `releaseConnection`'da reset eder.
- Schema adı regex `^[a-z0-9_]+$` ile doğrulanır — SQL injection savunması.
- `@Async` thread'lerde `TenantContext` otomatik taşınmaz — `TaskDecorator` gerekir ([RISK-10](DECISIONS.md#risk-10)).
- Tenant context null ise resolver `"public"` döner → public şema verisine (Company) erişilir.

### Platform Auth Akışı (K-50)

Platform kimlikleri (süperadmin + servis hesapları) `public` şemasında global yaşar — tenant kullanıcıları tenant şemasında kuralı değişmez. Ayrı bir auth yüzeyi: `/api/v1/platform/auth/*` + `/api/v1/platform/me`.

```mermaid
sequenceDiagram
    participant B as Browser (bare host)
    participant PAC as PlatformAuthController
    participant PAS as PlatformAuthService
    participant R as Redis
    participant DB as PostgreSQL (public)

    B->>PAC: POST /api/v1/platform/auth/login {email, password}
    PAC->>PAS: login()
    PAS->>DB: t_platform_users lookup (lockout: 5 deneme/15 dk)
    PAS->>R: refresh token store (tenant="platform" marker)
    PAS-->>B: scope=platform JWT (tenant claim YOK)<br/>sf_platform_* cookie'leri (path=/api/v1/platform)
    Note over PAS,DB: Refresh rotasyonu + reuse detection + logout jti blacklist<br/>tenant auth stack'iyle aynı desen (K-34)
    Note over B,DB: Servis hesapları stateless: X-API-Key header'ı<br/>(prefix lookup → SHA-256 karşılaştırma → scope'lar authority olur)
```

**Kritik noktalar:**

- Platform JWT'sinde `scope=platform` claim'i vardır ve `tenant` claim'i YOK — `JwtAuthenticationFilter` bu dalda `PlatformUserRepository.findTokenInvalidBefore` kullanır (tenant `t_users` tablosu `public` şemasında yoktur).
- Cookie'ler: `sf_platform_access_token` / `sf_platform_refresh_token` (httpOnly, path `/api/v1/platform`) — tenant cookie'lerinden ayrı; her iki cookie mevcutsa platform cookie'si kazanır.
- Her platform endpoint'i `authentication.principal.scope == 'platform'` şartıyla gated'dir — `platform:*` yetkisi taşıyan tenant JWT'si bile 403 alır (RISK-18 kapanışı).
- Platform bootstrap: `PlatformAdminBootstrapRunner` (`forgesys.bootstrap.platform-admin.*`, idempotent, default kapalı — dev profilinde açıktır).

### Tenant Switch / Impersonation Akışı (K-50)

Cross-tenant tenant-içi erişim **token exchange** ile — API mirroring YOK. Süperadmin, hedef tenant'ın en eski admin-capable kullanıcısı kimliğine bürünür.

```mermaid
sequenceDiagram
    participant P as Platform süperadmin<br/>(admin.host)
    participant SC as PlatformSwitchController
    participant R as Redis
    participant T as Tenant frontend<br/>({sub}.host)
    participant AE as /auth/platform-switch

    P->>SC: POST /api/v1/platform/companies/{id}/switch {reason}
    SC->>R: switch:code:<sha256> (tek kullanım, 30 sn TTL)<br/>switch:active:<actorId> guard (SET NX)
    SC-->>P: {switchCode, targetUrl}
    P->>T: targetUrl?switchCode=... (yeni sekme)
    T->>AE: POST /api/v1/auth/platform-switch {code}
    AE->>R: Lua GETDEL (atomic claim) + guard=jti
    AE-->>T: Impersonation JWT (TTL ~30 dk, refresh YOK)<br/>claims: sub=hedef admin, tenant=hedef şema,<br/>act=platform aktör, imp=true
    Note over T,AE: RISK-19 tenant==context kontrolü değişmeden geçerli.<br/>AuditorAware act claim'ini tercih eder; çıkış = mevcut logout<br/>(jti blacklist + guard temizliği). Aktif tenant başına 1 impersonation.
```

**Kritik noktalar:**

- Switch kodu tek kullanımlıktır; schema uyuşmazlığı (kod hedef şeması ≠ Host'tan çözülen tenant) durumunda bile yakılır → 401.
- Tenant tarafında `/users/me` impersonation bilgisini döner (`act` aktör) → frontend `ImpersonationBanner` gösterir.
- Servis hesapları da `platform:tenant:access` scope'uyla aynı akışı programatik kullanabilir (token body'de de döner).

## Schema-per-Tenant Modeli

Tek PostgreSQL cluster, tek connection pool. Her tenant fiziksel olarak ayrı bir şemada (`tenant_<subdomain>`). Hibrid yaklaşım: schema isolation (data separation) + shared connection pool (operational simplicity).

```mermaid
flowchart TB
    subgraph PG[PostgreSQL]
        subgraph Public[public]
            TC[t_companies · t_tenant_verification_tokens<br/>t_plans · t_subscriptions · t_tenant_modules]
            TPU[t_platform_users · t_platform_api_keys<br/>t_platform_audit_logs]
        end
        subgraph T1["tenant_acme (her tenant için aynı yapı)"]
            IAM[t_users · t_user_accounts · t_user_profiles · t_auth_tokens<br/>t_roles · t_permissions · t_groups + join tabloları]
            LOG[t_audit_logs · t_login_history · t_request_logs · t_saved_views]
            MOD[t_projects · t_tasks<br/>apps: t_custom_app* · notes: t_notes · t_note_categories]
        end
    end
```

**Neden SCHEMA stratejisi (DISCRIMINATOR veya DATABASE değil)?**

- **SCHEMA:** Strong isolation + moderate cost. Backup/restore tenant bazında mümkün. `SET search_path` ile runtime switching — tek connection pool yeterli.
- **DISCRIMINATOR_COLUMN:** En düşük maliyet ama en zayıf isolation — tek `WHERE tenant_id = ?`'in unutulması tüm kiracıların verisini sızdırır. Bu platform için kabul edilemez.
- **DATABASE:** En güçlü isolation ama operational maliyet yüksek — per-tenant connection pool, migration koordinasyonu, backup zinciri.

### Migration'lar

Şema = migration dosyalarının kendisi (`persistence/src/main/resources/db/migration/`): `public/` (açılışta Flyway auto-config), `tenant/` (provisioning'de ve açılışta `TenantMigrationRunner` ile tüm tenant'lara), `module/<key>/` (modül aktivasyonunda; modül başına ayrı history `flyway_schema_history_mod_<key>`). Sıradaki numaralar [`persistence/AGENTS.md`](../persistence/AGENTS.md)'de. Refresh token'lar tabloda değil, Redis'te ([K-34](DECISIONS.md#k-34)).

**Tenant provisioning akışı** (`TenantProvisioningService`, K-21 iki-fazlı):

**Faz 1 — `createPendingCompany`** (`@Transactional`, hafif):
1. `validateUnique` (subdomain + schemaName; `email_domain` K-32 ile kaldırıldı).
2. `public.t_companies` satırı INSERT (status=`PROVISIONING`).
3. `public.t_tenant_verification_tokens` INSERT (token SHA-256 digest — RISK-30 hash-at-rest; admin email/password-hash/first/last name + expiresAt).
4. `MailSender.send(MailMessage)` ([K-48](DECISIONS.md#k-48)) — TENANT_VERIFY şablonu, link: `${appBaseUrl}/verify-tenant?token=...`.

**Faz 2 — `verifyAndProvision(token)`** (`@Transactional`, senkron ağır — kullanıcı linki tıklar):
1. Token valid mi? (`usedAt != null` → `TENANT_TOKEN_ALREADY_USED`, `expiresAt <= now` → `TENANT_TOKEN_EXPIRED`, yok → `TENANT_TOKEN_INVALID`). Company `PROVISIONING` değilse reject.
2. `CREATE SCHEMA IF NOT EXISTS tenant_<subdomain>` (raw JDBC — PostgreSQL implicit commit, transaction dışına kaçar; DEBT-10 partial).
3. Flyway programmatik: `db/migration/tenant/*.sql` yeni şemada migrate.
4. `TenantContext.setCurrentTenant("tenant_<subdomain>")` set et.
5. Admin user INSERT (email/password-hash token'dan, `emailVerified=true`) + `RbacSeeder.seedForCurrentTenant()` (Admin rolü + permission catalog); token'ın `adminPasswordHash`'i null'lanır (RISK-30 — rollback'te null da döner, DEBT-10 recovery bozulmaz).
6. `TenantContext.clear()` `finally`'de.
7. `Company.status = ACTIVE`, `token.usedAt = now`.
8. Transaction commit'inden sonra (afterCommit senkronizasyonu) sample data seeding ([K-47](DECISIONS.md#k-47)): `TenantSampleDataService` config gate (`forgesys.provisioning.sample-data.enabled`) + iki katman fail-safe; seed'in REQUIRES_NEW tx'i aktivasyon/subscription satırlarını görmek zorunda olduğundan bilinçli post-commit.

**Platform admin bootstrap** (K-50): `PlatformAdminBootstrapRunner` ilk HUMAN süperadmin'i `public.t_platform_users`'a oluşturur (idempotent, e-postaya göre; self-signup yok). Dev: sabit dev credential'ları. Prod: `.env`'deki `SYSTEM_EMAIL` (`PLATFORM_ADMIN_EMAIL` ile geçersiz kılınabilir; K-62 amend 3) + `init-secrets`'in ürettiği ilk şifre (K-62). Şifre kurtarma: `infra/tools/reset-platform-admin.sh` (K-62 amend 5).

> **DEBT-10 (kısmen çözüldü):** `createPendingCompany` tam transactional (yalnız DB write). `verifyAndProvision` `@Transactional` işaretli ama `CREATE SCHEMA` implicit commit → DDL transaction dışına kaçar. Recovery idempotency ile (`IF NOT EXISTS`, `usedAt` guard). Tam transactional DDL PostgreSQL'de mümkün değil.

## Modül Bağımlılık Grafiği

```mermaid
flowchart LR
    Common[common<br/>TenantContext<br/>shared exceptions]
    Persistence[persistence<br/>JPA entities<br/>multi-tenancy infra<br/>Flyway]
    Backend[backend<br/>Spring Boot app<br/>executable jar]
    Frontend[frontend<br/>React SPA<br/>independent]

    Common --> Persistence
    Persistence --> Backend
    Frontend -. "npm build (Maven)" .-> Backend

    style Common fill:#fef3c7
    style Persistence fill:#dbeafe
    style Backend fill:#dcfce7
    style Frontend fill:#fce7f3
```

- **`common`** — Spring/JPA YOK. Yalnız `TenantContext` + paylaşılan exception'lar.
- **`persistence`** — JPA entity'ler, repository'ler, Hibernate multi-tenancy altyapısı, Flyway migration. `common`'a bağımlı.
- **`backend`** — Spring Boot uygulaması (controller/service/security/config). `common` + `persistence`'a bağımlı. **Tek executable jar üretir.**
- **`frontend`** — React SPA. Maven build backend jar'ına static gömülür; bağımsız npm script ile de çalışır.

Döngüsel bağımlılık YASAK. Kök pom yalnız aggregator + version management (lightweight parent); modüllere bağımlılık dayatmaz.

## Entity Hiyerarşisi

```mermaid
classDiagram
    class AuditEntity {
        <<MappedSuperclass>>
        +OffsetDateTime createdDate
        +OffsetDateTime updatedDate
        +String createdBy
        +String updatedBy
    }
    class SoftDeleteAuditEntity {
        <<MappedSuperclass>>
        +boolean isDeleted
        +OffsetDateTime deletedAt
        +Long version
    }
    class BaseEntity {
        +UUID id
    }
    class GeneratedIdAuditEntity {
        +UUID id
    }

    AuditEntity <|-- SoftDeleteAuditEntity
    AuditEntity <|-- GeneratedIdAuditEntity
    SoftDeleteAuditEntity <|-- BaseEntity

    class Company
    class User
    class UserAccount {
        @MapsId
    }
    class UserProfile {
        @MapsId
    }
    class Role
    class Permission
    class Group
    class TenantVerificationToken
    class Plan
    class Subscription
    class TenantModule
    class PlatformUser
    class PlatformApiKey
    class PlatformAuditLog
    class Project
    class Task
    class AuditLog
    class LoginHistory
    class RequestLog
    class CustomApp
    class CustomAppProperty
    class CustomAppRecord
    class CustomAppRecordValue
    class CustomAppView
    class Note
    class NoteCategory

    BaseEntity <|-- Company
    BaseEntity <|-- User
    BaseEntity <|-- Role
    BaseEntity <|-- Permission
    BaseEntity <|-- Group
    BaseEntity <|-- Project
    BaseEntity <|-- Task
    BaseEntity <|-- CustomApp
    BaseEntity <|-- CustomAppProperty
    BaseEntity <|-- CustomAppRecord
    BaseEntity <|-- CustomAppView
    BaseEntity <|-- Note
    BaseEntity <|-- NoteCategory
    SoftDeleteAuditEntity <|-- UserAccount
    SoftDeleteAuditEntity <|-- UserProfile
    GeneratedIdAuditEntity <|-- TenantVerificationToken
    GeneratedIdAuditEntity <|-- UserAuthToken
    GeneratedIdAuditEntity <|-- Plan
    GeneratedIdAuditEntity <|-- AuditLog
    GeneratedIdAuditEntity <|-- LoginHistory
    GeneratedIdAuditEntity <|-- RequestLog
    GeneratedIdAuditEntity <|-- CustomAppRecordValue
    GeneratedIdAuditEntity <|-- PlatformUser
    GeneratedIdAuditEntity <|-- PlatformApiKey
    GeneratedIdAuditEntity <|-- PlatformAuditLog
```

- Soft-delete Hibernate `@Filter` ile otomatik gizlenir; ID'ler UUID, tablolar `t_` önekli. Kurallar ve tuzaklar: `persistence/AGENTS.md`.
- `GeneratedIdAuditEntity` (soft-delete'siz) = append-only veya tek kullanımlık kayıtlar: log'lar, token'lar, platform kimlikleri, `CustomAppRecordValue` (hücre temizleme = satır silme), `SavedView`.
- Liste okumaları entity değil Criteria DTO projection'dır ([K-49](DECISIONS.md#k-49)). Proje = tipli konteyner (TASKS/NOTES/APPS); içerik çapaları düz `project_id` UUID kolonları ([K-45](DECISIONS.md#k-45)).

> Detaylar: [`persistence/AGENTS.md`](../persistence/AGENTS.md)

## Konfigürasyon Profilleri

Aktif profil `SPRING_PROFILES_ACTIVE` (default `dev`). Tüm `forgesys.*` anahtarları yaml dosyalarında yorumlarıyla durur (`backend/src/main/resources/application*.yaml`).

| Profil | Veritabanı | Kullanım | Mail |
|--------|------------|----------|------|
| `dev` | Yığının PostgreSQL'i `127.0.0.1:5432` (şifre/pepper/JWT `infra/secrets/`'tan) | IDE | mail şifresi varsa (`.env`'de `MAIL_PASSWORD` — dev yaml `.env`'i okur — ya da `infra/secrets/spring/mail/password`) `SmtpMailSender` → `mail.aydn.dev:465`, yoksa `LogMailSender` (log'a) |
| `dev,smtp` | aynı | E2E / zorunlu SMTP | `SmtpMailSender` (şifresiz de); E2E env ile Mailpit `:1025` |
| `prod` | PostgreSQL (compose iç ağı) | `docker-compose.yml` app konteyneri | `SmtpMailSender` (`MAIL_HOST` boşsa açılmaz) |
| `test` | H2 `MODE=PostgreSQL` | `@SpringBootTest` | `InMemoryMailSender` |

- `ddl-auto=none` ZORUNLU (asla `validate` — schema-per-tenant'ta açılışta çöker); şema tamamen Flyway'de. Test istisnası: `create-drop` + `flyway.enabled=false` (H2 `JSONB`/partial index/`search_path` desteklemez → çok-kiracılık ve JSONB gerçek PG'de gated IT'lerle test edilir: `-Dforgesys.pg.it=true`).
- Prod'a özgü: gizli değerler `configtree:/run/secrets/forgesys/`; `server.request.header.forwarded.strategy=web-server`; management ayrı port 8081 (`health,info,prometheus`, iç ağ); springdoc kapalı; cookie'ler `Secure`.

## İlgili Dokümanlar

- [`README.md`](../README.md) — kurulum, build komutları, prod
- [`DECISIONS.md`](DECISIONS.md) — karar kayıtları · [`ROADMAP.md`](ROADMAP.md) — kalan işler
- [`reference/endpoints.md`](reference/endpoints.md) — endpoint kataloğu · [`CODE_NOTES.md`](CODE_NOTES.md) — kod "neden" notları
- Modül kuralları: [`AGENTS.md`](../AGENTS.md) + `common/`, `persistence/`, `backend/`, `frontend/` altındaki `AGENTS.md`'ler
