# forgesys

[![License: Apache-2.0](https://img.shields.io/badge/license-Apache--2.0-blue.svg)](LICENSE)
[![Java](https://img.shields.io/badge/Java-21-orange.svg)](https://openjdk.org/projects/jdk/21/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.2-brightgreen.svg)](https://spring.io/projects/spring-boot)
[![React](https://img.shields.io/badge/React-19-61dafb.svg)](https://react.dev)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-18-336791.svg)](https://www.postgresql.org)
[![Version](https://img.shields.io/badge/version-0.2.1-lightgrey.svg)]()

**Modüler çok-kiracılı (multi-tenant) SaaS platformu.** Şirketler (tenant) kayıt olur, kendi alt alan adlarında (`<şirket>.<domain>`) ekiplerini yönetir, plana göre built-in modülleri açar ya da kendi **custom app**'lerini (Notion/Airtable tarzı) kurar.

## Özellikler

- **Schema-per-tenant** izolasyon (subdomain → şema; Flyway tenant başına), gerçek PostgreSQL üzerinde izolasyon testleri
- **Kimlik:** RS256 JWT httpOnly cookie + Redis'te dönen refresh token (reuse detection), anında iptal, brute-force kilidi, rate limit, peppered BCrypt
- **RBAC:** kullanıcı/rol/grup/izin, rol kalıtımı, `all_permissions`, son-admin koruması; oturum listesi ve uzaktan iptal
- **Audit:** append-only audit + login geçmişi + request log (90 gün saklama)
- **Modüller:** Projects & Tasks (Kanban), Notes, Custom App Builder (JSONB; tablo/board/takvim/liste/galeri görünümleri); FREE/PRO/ENTERPRISE plan bazlı aktivasyon
- **Platform konsolu:** global süperadmin, tenant yaşam döngüsü, tenant'a güvenli giriş (impersonation), servis hesapları (`X-API-Key`)
- **Kullanıcı yaşam döngüsü:** iki fazlı şirket kaydı, e-posta doğrulama, şifre sıfırlama (SMTP)
- **Arayüz:** React 19 admin console — açık/koyu tema, mobilde kart görünümlü tablolar, TR/EN

Kalan işler: [`docs/ROADMAP.md`](docs/ROADMAP.md) · Kararlar: [`docs/DECISIONS.md`](docs/DECISIONS.md) · Mimari: [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)

## Teknoloji

Java 21 · Spring Boot 4.2 · Hibernate 7 · PostgreSQL 18 · Redis 8 · Flyway · React 19 + TypeScript + Vite 8 + Tailwind 4 · Traefik 3 (prod TLS) · Docker Compose.

## Production

Tek yapılandırma dosyası `.env`; kurulum adımları dosyanın başında yazılı ([`.env.example`](.env.example)).

```bash
cp .env.example .env        # yalnız REQUIRED bloğu: domain, ACME e-postası, Cloudflare token, admin e-postası, SMTP
docker compose -f docker-compose-prod.yml up -d --build
```

Traefik `BASE_DOMAIN` + `*.BASE_DOMAIN` wildcard sertifikasını (Let's Encrypt, Cloudflare DNS-01) kendisi alır — token önce ön kontrolden geçer. DB şifresi, pepper, JWT anahtarları ve ilk platform admin şifresi ilk açılışta `infra/secrets/`'a üretilir. Prometheus + Alertmanager alarmları `ALERT_EMAIL`'e yollar (arayüzler yalnız SSH tüneliyle). **Yedek:** `infra/secrets/` + `infra/data/`. Ayrıntı: [K-62](docs/DECISIONS.md#k-62), [K-63](docs/DECISIONS.md#k-63).

### Yerel prod denemesi

Sunucuya çıkmadan önce **aynı prod yığını** (Traefik TLS, `prod` profili, üretilen secret'lar, readiness kapısı, izleme) bu makinede; `.env` gerekmez ([`local-prod.env`](local-prod.env)). Mail **gerçek** SMTP'den gider — ayarlar commit edilmeyen `infra/local/mail.env`'de (ilk kurulumda bir kez oluştur):

```bash
# infra/local/mail.env — örnek: port 465 (implicit TLS) sunucu
MAIL_HOST=mail.example.com
MAIL_PORT=465
MAIL_SMTP_SSL=true
MAIL_SMTP_STARTTLS=false
MAIL_USERNAME=app@example.com
MAIL_PASSWORD=...
MAIL_FROM=ForgeSys <app@example.com>   # SMTP hesabının kendi adresi
ALERT_EMAIL=app@example.com             # Prometheus alarm alıcısı (boş = yalnız arayüz)
```

```bash
docker compose --env-file local-prod.env --env-file infra/local/mail.env up -d --build --wait   # https://localhost
docker compose --env-file local-prod.env --env-file infra/local/mail.env down                   # durdur (veri infra/local/'da kalır)
```

Sunucudan farkı yalnız domain (`localhost`) ve sertifika (self-signed). Mailler gerçek adreslere gider — E2E bu yığına karşı koşmaz (Mailpit okur), kendi modunda koşar (aşağıda). Tüm durum `infra/local/`'da — dev veritabanına dokunmaz, dev ortamıyla aynı anda çalışabilir. Platform konsolu: https://localhost/platform/login (`platform-admin@forgesys.dev` / `change-me-platform-admin`). Sıfırlamak: `down` + `rm -rf infra/local` (Linux'ta `sudo`).

## Geliştirme ortamı

Ön koşullar: JDK 21, Docker (Compose v2), Node 24.19 (`.nvmrc`; `nvm use`).

```bash
./mvnw clean install                 # tüm modüller + testler (H2 — Docker gerekmez)
docker compose up -d                 # PostgreSQL + Redis + Mailpit (http://localhost:8025)
# Backend: ForgeSysApplication'ı IDE'den çalıştır (dev profili) — veya: ./mvnw -pl backend spring-boot:run
cd frontend && npm ci && npm run dev # http://localhost:3000 (/api -> :8080 proxy)
```

- **IntelliJ:** hazır çalıştırma yapılandırmaları `.run/` altında; hangisi ne zaman: [`.run/README.md`](.run/README.md)
- Tenant'lar `http://<şirket>.localhost:3000` adresinde; kayıt: http://localhost:3000/register
- Platform konsolu: http://localhost:3000/platform/login (`platform-admin@forgesys.dev` / `change-me-platform-admin`)
- Swagger UI (yalnız dev): http://localhost:8080/swagger-ui.html
- DB: `localhost:5432` (`forgesys` / `forgeadmin` / `forgepassword`) · Redis: `localhost:6379`

### Profiller

| Profil | DB | Kullanım |
|--------|----|---------|
| `dev` (varsayılan) | PostgreSQL (localhost default'ları gömülü) | IDE; mail konsola loglanır |
| `dev,smtp` | aynı | Gerçek SMTP → Mailpit (E2E bunu kullanır) |
| `prod` | PostgreSQL | `docker-compose-prod.yml` |
| `test` | H2 (`MODE=PostgreSQL`) | `@SpringBootTest` |

Profil ayrıntıları: [ARCHITECTURE.md](docs/ARCHITECTURE.md#konfigürasyon-profilleri). Mail şablonları `infra/templates/mail/` (TR/EN); SPF/DKIM notları: [`docs/MAIL_RUNBOOK.md`](docs/MAIL_RUNBOOK.md).

## Build komutları

```bash
# Maven
./mvnw clean install                          # full build (frontend npm ci + build jar'a gömülür)
./mvnw clean install -pl backend -am          # yalnız backend (CI backend job'u)
./mvnw -pl backend test -Dtest=AuditingTest#shouldAudit

# Gerçek PostgreSQL + Redis testleri (Testcontainers, Docker gerekir) — CI integration job'unun aynısı
./mvnw -pl backend -am test -Dtest='*IT,CrossTenantIsolationTest' -Dforgesys.pg.it=true -Dforgesys.redis.it=true -Dsurefire.failIfNoSpecifiedTests=false
# OrbStack/Colima: export DOCKER_HOST=unix://$HOME/.orbstack/run/docker.sock TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock

# Frontend
cd frontend
npm ci              # lock'taki birebir ağaç (K-60); bağımlılık eklerken: npm install <paket>@<sürüm> + lock'u commit'le
npm run lint        # oxlint
npm test            # vitest
npm run build       # tsc -b && vite build
```

### E2E (Playwright)

Prod benzeri tek jar (gömülü SPA) üzerinde signup / oturum / şifre sıfırlama / modül CRUD; mailler Mailpit'ten okunur. Jar **kendi portunda (`:8090`) ve her çalıştırmada sıfırdan kurulan `forgesys_e2e` veritabanıyla** başlar — dev veritabanına ve `:8080`'deki dev sunucuna dokunmaz. Her spec kendi tenant'ını açar.

```bash
docker compose up -d db redis mailpit
./mvnw clean package -DskipTests      # full reactor (jar'a SPA gömülür)
cd frontend && npx playwright install chromium   # bir kez
npm run e2e                           # forgesys_e2e'yi sıfırlar, jar'ı :8090'da başlatır, sonra kapatır
```

## API

Tüm endpoint'ler `/api/v1/*` altında; hatalar tek tip `ApiErrorResponse` (`code` + `traceId` + `fields[]`). Katalog: [`docs/reference/endpoints.md`](docs/reference/endpoints.md) · canlı şema (dev): `/v3/api-docs`.

## Katkı

`develop`'a PR (squash merge), dal adı `feat/SF-NN-kisa-aciklama`, Conventional Commits. PR öncesi: `./mvnw test`, `npm run lint`, `npm test`. Kurallar: [`AGENTS.md`](AGENTS.md) (kök + modül bazlı).

## Sorun giderme

- **Port kullanımda (8080 / 3000 / 5432; yerel prod ve sunucu: 80 / 443)** → `lsof -i :8080` · sunucuda `sudo ss -ltnp | grep -E ':(80|443) '`
- **DB'yi sıfırlamak** → `docker compose down && rm -rf infra/data/postgres && docker compose up -d` (şema Flyway ile baştan kurulur)
- **Flyway checksum hatası** → pre-1.0 migration'ları birleştirildi ([K-36](docs/DECISIONS.md#k-36)); eski yerel DB'yi yukarıdaki gibi sıfırla
- **Jar frontend'i servis etmiyor** → `./mvnw clean install` (full reactor)
- **Vite native binding bulunamıyor** → `nvm use` ardından `rm -rf node_modules && npm ci`
- **Prometheus** → dev: `localhost:8080/actuator/prometheus`; prod: management portu 8081 yalnız iç ağda

## License

[Apache License 2.0](LICENSE).
