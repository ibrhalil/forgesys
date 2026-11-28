# IntelliJ çalıştırma yapılandırmaları

Bu klasördeki `*.run.xml` dosyalarını IntelliJ otomatik yükler. Sağ üstteki çalıştırma listesinde dört klasör halinde görünürler. Komutların tamamı ve açıklamaları [README](../README.md) dosyasında; bu dosya yalnızca "hangi düğmeye hangi sırayla basılır" sorusunu yanıtlar.

## Günlük geliştirme — `1 Dev`

Sırayla çalıştır:

0. **Build - full** (`2 Build` klasöründe): `git pull` sonrası, bağımlılık değişince veya PR öncesi gerekir; her açılışta şart değil.
   - Maven bağımlılıklarını ve `frontend/node_modules`'u (`npm ci`) lock dosyalarına göre günceller.
   - Tüm testleri koşar.
   - SPA'yı build edip jar'a gömer.
   - Docker imajı veya container'ı **güncellemez**.
1. **Dev 1 - Docker (db, redis, mailpit)**: PostgreSQL, Redis ve Mailpit'i başlatır (http://localhost:8025).
   - Yalnızca altyapıyı açar: imaj sürümleri sabit, uygulama container'ı yok.
   - Değiştirdiğin kod buraya hiç girmez.
2. **Dev 2 - Backend :8080**: `ForgeSysApplication`'ı `dev` profiliyle çalıştırır (debug için Debug düğmesini kullan).
   - Değişen Java kodunu IntelliJ başlatmadan önce kendisi derler; build gerekmez.
3. **Dev 3 - Frontend :3000**: Vite geliştirme sunucusunu başlatır.
   - `src/`'yi canlı sunar; kaydettiğin anda tarayıcıya yansır, build gerekmez.

> Uygulamayı her zaman **:3000** üzerinden kullan. `:8080` da arayüzü gösterir ama son full build'deki eski SPA kopyasını sunar.
> Uygulamanın **Docker imajını** güncellemek, yani kodunu container içinde çalıştırmak için **Local prod 1 - up** kullan (aşağıda). İmaj Dockerfile içinde baştan build edilir; yereldeki full build'i kullanmaz.

Ardından:

- Tenant: `http://<şirket>.localhost:3000` (ör. http://abc.localhost:3000/login)
- Kayıt: http://localhost:3000/register
- Platform konsolu: http://localhost:3000/platform/login (`platform-admin@forgesys.dev` / `change-me-platform-admin`)

## Build — `2 Build`

| Yapılandırma | Ne zaman |
|---|---|
| Build - full | `git pull` sonrası, bağımlılık değişince veya PR öncesi: tüm modüller, testler ve `npm ci`. SPA jar'a gömülür. |
| Build - full, skip tests | E2E'den önce: testsiz tam jar (SPA dahil). |
| Build - backend only, skip tests | Yalnız backend değiştiğinde hızlı build. Jar'da SPA **olmaz**. |

## Test — `3 Test`

| Yapılandırma | Not |
|---|---|
| Test - backend | Backend testleri (H2, Docker gerekmez) |
| Test - frontend lint / unit | `npm run lint` / `npm test` |
| Test - E2E (isolated :8090) | Önce **Dev 1** ve **Build - full, skip tests** çalışmış olmalı. Jar'ı `:8090`'da, her seferinde sıfırlanan `forgesys_e2e` veritabanıyla açar ve sonra kapatır. Dev veritabanına dokunmaz. |

PR öncesi minimum: **Build - full** + **Test - frontend lint** + **Test - frontend unit**.

## Sunucuya çıkmadan önce — `4 Local prod`

Sunucudaki yığının aynısını (Traefik HTTPS, `prod` profili, üretilen secret'lar, izleme) bu makinede açar. Veriler `infra/local/`'da tutulur; dev ortamıyla aynı anda çalışabilir.

1. **Local prod 1 - up**: Build alır ve başlatır. Tüm servisler sağlıklı olunca biter. Adres: https://localhost; self-signed sertifika uyarısını tarayıcıda geç.
2. **Local prod 2 - app logs**: Uygulama loglarını canlı izler.
3. **Local prod 3 - E2E**: Aynı E2E testlerini bu yığına karşı çalıştırır.
4. **Local prod 4 - down**: Yığını durdurur. Veriler kalır; tamamen sıfırlamak için `rm -rf infra/local`.

- Mailler: http://localhost:8026
- Platform konsolu: https://localhost/platform/login (`platform-admin@forgesys.dev` / `change-me-platform-admin`)
- Kod değiştiyse tekrar **Local prod 1 - up**: imaj yeniden build edilir, veriler korunur.

Bu adımlar sorunsuzsa sunucu (VPS) tarafı: `.env.example` → `.env`, ardından `docker compose -f docker-compose-prod.yml up -d --build` ([README → Production](../README.md#production)).
