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

## Çalışma modları

Her makinede **tek Docker yığını** (`docker-compose.yml`), **tek ayar dosyası** (kökteki `.env`) ve **tek veri seti** (`infra/`). Sunucu ile geliştirici makinesinin farkı yalnız `.env`'deki birkaç satır ([`.env.example`](.env.example) sonundaki DEVELOPER MACHINE bloğu) — [K-65](docs/DECISIONS.md#k-65), [K-66](docs/DECISIONS.md#k-66). IDE'deki backend de yığının veritabanını ve `infra/secrets/`'ını kullanır: modlar arasında geçince veriler ve oturumlar aynı kalır.

| Mod | Ne için | Nasıl açılır | Backend | Veri | Mail |
|-----|---------|--------------|---------|------|------|
| **dev** | Günlük geliştirme | `docker compose up -d db redis` + IDE (`dev` profili) + `npm run dev` | IDE `:8080` | `infra/` | Mail şifresi varsa gerçek SMTP (`mail.aydn.dev:465`), yoksa log (şifre: `.env`'de `MAIL_PASSWORD`, IDE backend'i yeniden başlat) |
| **yalnız frontend** | Backend'i açmadan arayüz | `.env`'de `DEV_API_TARGET` + `npm run dev` | yerel yığın veya sunucu | hedefinki | hedefinki |
| **yerel prod** | Sunucuya çıkmadan prova | `docker compose up -d --build --wait` → https://localhost | Docker (`prod` profili) | `infra/` | `.env`: gerçek SMTP veya Mailpit |
| **prod** | Sunucu | aynı komut | Docker (`prod` profili) | sunucunun `infra/`'sı | Gerçek SMTP |
| **remote debug** | Çalışan uygulamayı debug | `.env`'de `APP_JAVA_OPTS` + IntelliJ **RemoteDebug** | Docker | — | — |
| **canlı veriyle** | Yerelde bulunamayan canlı hata (son çare) | `infra/tools/live-backend.sh` + `npm run dev` | bu makine, sunucunun DB/Redis'i | **canlı** | Yalnız log |
| **e2e** | Uçtan uca test | `npm run e2e` (jar `:8090`) | jar | aynı Postgres'te ayrı `forgesys_e2e` | Mailpit |
| **test** | Birim/entegrasyon testleri | `./mvnw clean install` | — | H2 (bellek) | Bellekte |

Spring profilleri: [ARCHITECTURE.md](docs/ARCHITECTURE.md#konfigürasyon-profilleri).

## Production

Tek yapılandırma dosyası `.env`; kurulum adımları dosyanın başında yazılı ([`.env.example`](.env.example)).

```bash
cp .env.example .env        # REQUIRED bloğu: domain, sistem e-postası (SYSTEM_EMAIL), SMTP + TLS bloğundan A ya da B
docker compose up -d --build --wait
```

**TLS — iki yol** ([K-62 amend 4](docs/DECISIONS.md#k-62)):
- **A) Yığındaki Traefik** (`COMPOSE_PROFILES=gateway`): `BASE_DOMAIN` + `*.BASE_DOMAIN` wildcard sertifikasını (Let's Encrypt, Cloudflare DNS-01) kendisi alır, 80/443'ü yayınlar — token önce ön kontrolden geçer.
- **B) Kendi Traefik'in** (aynı sunucuda): `gateway` profilini ve Cloudflare token'ı `.env`'e koyma → [Kendi Traefik'inle](#kendi-traefikinle).

DB şifresi, pepper, JWT anahtarları ve ilk platform admin şifresi ilk açılışta `infra/secrets/`'a üretilir. Prometheus + Alertmanager alarmları `ALERT_EMAIL`'e yollar (arayüzler yalnız SSH tüneliyle). **Yedek:** `infra/secrets/` + `infra/data/`. Ayrıntı: [K-62](docs/DECISIONS.md#k-62), [K-63](docs/DECISIONS.md#k-63).

### Kendi Traefik'inle

Yığındaki gateway açılmaz; uygulama `forgesys_forgesys-net` ağında `8080` (uygulama) ve `8081` (readiness) portlarını yalnız iç ağa açar. Senin Traefik'in şunları yapar: TLS (`BASE_DOMAIN` + `*.BASE_DOMAIN` wildcard), HTTP→HTTPS yönlendirme, isteği **Host başlığı değişmeden** uygulamaya iletme. Uygulama `X-Forwarded-*`'a yalnız Docker iç ağ aralıklarından güvenir, bu yüzden Traefik'in o ağa bağlanması gerekir.

1. DNS (Cloudflare, "DNS only"): `A <BASE_DOMAIN>` ve `A *.<BASE_DOMAIN>` → sunucu IP'si. `BASE_DOMAIN` için ana alan adının kendisini değil bir alt alan seç (proje varsayılanı `forgesys.aydn.dev`): tenant'lar `acme.forgesys.aydn.dev` olur ve `*.aydn.dev` sertifikan bunu **kapsamaz** (wildcard yalnız tek etiket). Bir üstteki `*.aydn.dev` DNS kaydı da `acme.forgesys.aydn.dev`'e ulaşmaz (`forgesys.aydn.dev` adı varken altı wildcard'dan çözülmez), bu yüzden `*.forgesys.aydn.dev` kaydı ayrıca gerekir.
2. `.env`: `BASE_DOMAIN=...`, `COMPOSE_PROFILES` ve `CLOUDFLARE_DNS_API_TOKEN` satırları yok; Traefik'inde entrypoint adın `websecure` değilse `TRAEFIK_ENTRYPOINT`, sertifika çözümleyicinin adı için `TRAEFIK_CERTRESOLVER` (static config'teki `certificatesResolvers:` altındaki ad; DNS-01 olmalı).
3. Önce `docker compose up -d --build --wait` (ağı oluşturur), sonra Traefik'i o ağa bağla. Traefik'in compose'unda kalıcı hali:
   ```yaml
   services:
     traefik:
       networks: [<mevcut ağların>, forgesys]
   networks:
     forgesys: { external: true, name: forgesys_forgesys-net }
   ```
   (Tek seferlik deneme: `docker network connect forgesys_forgesys-net <traefik-container>`; container yeniden oluşunca gider.)
4. **Docker provider** kullanıyorsan app'in label'ları yeter (Traefik v3 söz dizimi; `traefik.enable` istiyorsa dahil). **File provider** kullanıyorsan dynamic dosyana ekle:
   ```yaml
   http:
     routers:
       forgesys:
         rule: "Host(`<BASE_DOMAIN>`) || HostRegexp(`^[^.]+\\.<BASE_DOMAIN kaçışlı>$`)"
         entryPoints: [websecure]
         service: forgesys
         tls:
           certResolver: <çözümleyici>
           domains: [{ main: "<BASE_DOMAIN>", sans: ["*.<BASE_DOMAIN>"] }]
     services:
       forgesys:
         loadBalancer:
           servers: [{ url: "http://forgesys-app:8080" }]
           healthCheck: { path: /actuator/health/readiness, port: 8081, interval: 5s, timeout: 3s }
   ```
5. Kontrol: `https://admin.<BASE_DOMAIN>/login` (platform konsolu) açılıyor, Traefik log'unda sertifika hatası yok. Platform konsolu ve API'si **yalnız** `admin.<BASE_DOMAIN>`'de çalışır (başka host'ta API 404, eski `/platform/*` linkleri oraya yönlenir); `admin` tenant adı olarak alınamaz. Ek DNS/sertifika gerekmez, `*.<BASE_DOMAIN>` kapsar.
6. İsteğe bağlı: konsolu yalnız kendi ağından (ör. Tailscale `100.64.0.0/10`) açmak için Traefik'inde `admin.<BASE_DOMAIN>` için ayrı, **yüksek öncelikli** bir router + `ipAllowList` ekle (öncelik şart: wildcard kuralı daha uzun olduğu için aksi hâlde onu geçer). Örnek (file provider; sunucuda denenmeli):
   ```yaml
   http:
     routers:
       forgesys-admin:
         rule: "Host(`admin.<BASE_DOMAIN>`)"
         priority: 10000
         entryPoints: [websecure]
         service: forgesys@docker      # app'in label'larının oluşturduğu servis
         middlewares: [forgesys-admin-ips]
         tls: {}
     middlewares:
       forgesys-admin-ips:
         ipAllowList: { sourceRange: ["100.64.0.0/10"] }
   ```

`<x>.<BASE_DOMAIN>` biçimindeki **her ad** tenant sayılır ve ForgeSys'e gider (wildcard kuralı daha uzun olduğu için başka servisin kuralını geçer). `BASE_DOMAIN`'in altına başka servis koyma; diğer servislerin `aydn.dev`'in başka adlarında (ör. `mail.aydn.dev`) kalır.

### Platform admin şifresi

İlk şifre `infra/secrets/forgesys/bootstrap/platform-admin/password` dosyasında (loglanmaz). Unutulduysa, hesap kilitlendiyse ya da dosyadakiyle uyuşmuyorsa (hesap şifre üretilmeden önce açıldıysa olur) tek komut:

```bash
infra/tools/reset-platform-admin.sh              # yeni şifreyi sorar (en az 12 karakter)
infra/tools/reset-platform-admin.sh --generate   # rastgele üretir, bir kez ekrana yazar
```

Çalışan yığın yeniden başlamaz. Komut şifreyi yukarıdaki dosyaya yazar (dosya her zaman güncel kalır), tek seferlik bir uygulama container'ında admin'in şifresini değiştirir, hesabı açar/kilidini kaldırır ve **tüm platform oturumlarını kapatır**. Şifre ortam değişkeni, argüman ya da log olarak geçmez; başarısızsa eski dosya geri yazılır. Güncel kodla build edilmiş imaj gerekir (`docker compose up -d --build`). Ayrıntı: [K-62 amend 5](docs/DECISIONS.md#k-62).

### Yerel prod denemesi

Sunucuya çıkmadan önce **aynı yığın** (Traefik TLS, `prod` profili, üretilen secret'lar, readiness kapısı, izleme) bu makinede, dev ile aynı veriyle. `.env`'de `COMPOSE_PROFILES=gateway` olmalı (yığındaki Traefik; gerçek SMTP yerine Mailpit denenecekse `gateway,dev` — `.env.example` sonundaki DEVELOPER MACHINE bloğu):

```bash
docker compose up -d --build --wait   # https://localhost (tarayıcının sertifika uyarısını geç)
docker compose --profile '*' down     # her şeyi durdur (gateway ve Mailpit dahil; veri infra/'da kalır)
```

Sunucudan farkı yalnız domain (`localhost`) ve sertifika (self-signed). `.env`'de gerçek SMTP varsa mailler gerçek adreslere gider; Mailpit seçeneğiyle hiçbir mail makineden çıkmaz. Platform konsolu: https://admin.localhost/login (tarayıcı `*.localhost`'u kendisi çözer; `SYSTEM_EMAIL`, ya da `PLATFORM_ADMIN_EMAIL` verildiyse o; ilk şifre `infra/secrets/forgesys/bootstrap/platform-admin/password`).

### Remote debug

`.env`'de `APP_JAVA_OPTS` satırını aç ([`.env.example`](.env.example)), `docker compose up -d app`, IntelliJ'de **RemoteDebug** (`localhost:5005`). Sunucuda önce `ssh -L 5005:127.0.0.1:5005 <sunucu>`. Durduran (suspend) bir breakpoint o isteği bütün kullanıcılar için bekletir — sunucuda log yazan (suspend etmeyen) breakpoint kullan; iş bitince satırı kapatıp `up -d app`.

### Canlı veriyle debug (son çare)

Canlıdaki bir hata yerelde üretilemiyorsa: bu makinedeki backend sunucunun veritabanı ve Redis'iyle çalışır, frontend ve debugger yerelde.

1. `.env`'e `LIVE_SSH=kullanici@sunucu` (kullanıcı `docker` çalıştırabilmeli).
2. Sunucudaki sürümü derle: `git checkout <deploy edilen commit>` + **No Test Build** — daha yeni bir migration canlı veriye uygulanır.
3. IDE backend'ini durdur, **LiveBackend**'i çalıştır (veya `infra/tools/live-backend.sh`), sunucu adını yazarak onayla. Sonra `npm run dev` → `http://<tenant>.localhost:3000`, debugger **LiveBackendDebug** (`localhost:5006`).

**Tam bağlantıdır:** açılıştaki migration'lar ve her yazma canlıya gider. Sunucunun DB şifresi ve pepper'ı SSH ile yalnız bellekte tutulur; platform admin bootstrap kapalı, mailler gönderilmez (yalnız log); log `infra/logs/live.log` (canlı veri içerir — iş bitince sil). Yalnız DB istemcisi için: `ssh -L 15432:127.0.0.1:5432 <sunucu>` → `localhost:15432`, şifre `ssh <sunucu> docker exec forgesys-app cat /run/secrets/forgesys/spring/datasource/password`.

## Geliştirme ortamı

Ön koşullar: JDK 21, Docker (Compose v2), Node 24.19 (`.nvmrc`; `nvm use`).

Bir kez: `cp .env.example .env` ve dosyanın sonundaki DEVELOPER MACHINE satırlarını uygula (`BASE_DOMAIN=localhost`, sahte Cloudflare token; `SYSTEM_EMAIL` olduğu gibi kalır; mail için gerçek SMTP hesabı ya da Mailpit seçeneği).

```bash
./mvnw clean install                      # tüm modüller + testler (H2 — Docker gerekmez)
docker compose up -d db redis             # PostgreSQL + Redis (Mailpit yalnız E2E için: `docker compose up -d mailpit`)
# Backend: ForgeSysApplication'ı IDE'den çalıştır (dev profili) — veya: ./mvnw -pl backend spring-boot:run
cd frontend && npm ci && npm run dev      # http://localhost:3000 (/api -> :8080 proxy)
```

- **IntelliJ:** hazır çalıştırma yapılandırmaları `.run/` altında; hangisi ne zaman: [`.run/README.md`](.run/README.md)
- Tenant'lar `http://<şirket>.localhost:3000` adresinde; kayıt: http://localhost:3000/register
- Platform konsolu: http://admin.localhost:3000/login (`forgesys@aydn.dev`, dev ve prod'da aynı kurucu hesap; şifre `infra/secrets/forgesys/bootstrap/platform-admin/password`)
- Swagger UI (yalnız dev): http://localhost:8080/swagger-ui.html
- DB: `localhost:5432` (`forgesys` / `forgeadmin` / şifre `infra/secrets/spring/datasource/password`) · Redis: `localhost:6379` — ikisi de yalnız `127.0.0.1`
- Backend log'u: `infra/logs/dev.log` (yığındaki uygulamanınki `spring.log`)
- Frontend'i başka bir backend'e bağlamak: `.env`'de `DEV_API_TARGET=https://localhost` (yerel yığın) veya `https://<sunucu domaini>`; boş = IDE backend'i. Tarayıcı yine `<şirket>.localhost:3000`'de kalır.

Mail şablonları `infra/templates/mail/` (TR/EN); SPF/DKIM notları: [`docs/MAIL_RUNBOOK.md`](docs/MAIL_RUNBOOK.md).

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

Prod benzeri tek jar (gömülü SPA) üzerinde signup / oturum / şifre sıfırlama / modül CRUD; mailler Mailpit'ten okunur. Jar **kendi portunda (`:8090`) ve her çalıştırmada sıfırdan kurulan `forgesys_e2e` veritabanıyla** (yığının Postgres'inde) başlar — makinenin ana veritabanına ve `:8080`'deki dev sunucuna dokunmaz. Her spec kendi tenant'ını açar.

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

- **Port kullanımda (8080 / 3000 / 5432 / 6379; yerel prod ve sunucu: 80 / 443)** → `lsof -i :8080` · sunucuda `sudo ss -ltnp | grep -E ':(80|443) '`
- **Makinedeki veriyi sıfırlamak** → `docker compose --profile '*' down && rm -rf infra/data infra/secrets infra/logs` (Linux'ta `sudo`), sonra yeniden `up` (şema Flyway ile baştan kurulur, secret'lar yeniden üretilir)
- **`https://localhost` "no available server", app sürekli yeniden başlıyor, log'da `password authentication failed for user "forgeadmin"`** → `infra/secrets/` `infra/data/` olmadan silinmiş: `up` yeni şifre üretti, veritabanı eskisiyle kurulu. Eski `infra/secrets/` yedeği yoksa yukarıdaki gibi sıfırla (eski pepper olmadan mevcut kullanıcı şifreleri de çalışmaz). `infra/secrets/` + `infra/data/` hep birlikte yedeklenir/silinir
- **Linux'ta IDE backend'i `infra/secrets`'ı okuyamıyor / `infra/logs`'a yazamıyor** → dosyalar konteyner UID'lerine ait (macOS/Windows'ta sorun yok); `LOGGING_FILE_NAME=` ile log dosyasını kapat, secret'lar için `sudo chmod -R a+rX infra/secrets` (her `up` sonrası)
- **Flyway checksum hatası** → pre-1.0 migration'ları birleştirildi ([K-36](docs/DECISIONS.md#k-36)); eski yerel DB'yi yukarıdaki gibi sıfırla
- **Jar frontend'i servis etmiyor** → `./mvnw clean install` (full reactor)
- **Vite native binding bulunamıyor** → `nvm use` ardından `rm -rf node_modules && npm ci`
- **Prometheus** → dev: `localhost:8080/actuator/prometheus`; prod: management portu 8081 yalnız iç ağda

## License

[Apache License 2.0](LICENSE).
