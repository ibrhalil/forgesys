# IntelliJ çalıştırma yapılandırmaları

IntelliJ'de sağ üstteki çalıştırma listesinde görünürler. Hepsi aynı Docker yığınını, kökteki `.env`'i ve `infra/` altındaki veriyi kullanır ([README → Çalışma modları](../README.md#çalışma-modları)).

## Günlük geliştirme

| Sıra | Yapılandırma | Ne yapar |
|---|---|---|
| 1 | **Full Build [clean,install]** | Bağımlılıkları günceller, testleri koşar. `git pull` sonrası yeterli, her seferinde şart değil. |
| 2 | **DockerUp** | PostgreSQL ve Redis'i açar. Dev'de mail, `.env`'de `MAIL_PASSWORD` varsa gerçek SMTP ile gider (backend'i yeniden başlat), yoksa log'a yazılır; Mailpit yalnız E2E içindir (`docker compose up -d mailpit`, http://localhost:8025). |
| 3 | **ForgeSysApp** | Backend (`:8080`), yığının veritabanıyla. Log: `infra/logs/dev.log`. |
| 4 | **FrontendRun** | Frontend: http://localhost:3000. Tarayıcıda bunu kullan. |

Tenant girişi: `http://<şirket>.localhost:3000/login`

## Sunucuya çıkmadan önce prod denemesi

| Yapılandırma | Ne yapar |
|---|---|
| **LocalProdUp** | Sunucudaki yığının tamamını açar: https://localhost. Kodun Docker imajına bu adımda girer. Tarayıcının sertifika uyarısını geç. |
| **DockerDown** | Yığındaki her şeyi kapatır (gateway ve Mailpit dahil). Veriler `infra/` altında kalır. |

- Platform konsolu: https://admin.localhost/login (`.env`'deki `SYSTEM_EMAIL`; ilk şifre `infra/secrets/forgesys/bootstrap/platform-admin/password`)
- Dev ile aynı veriyi görür. `.env`'de gerçek SMTP varsa mailler gerçek adreslere gider.

## Debug

| Yapılandırma | Ne yapar |
|---|---|
| **RemoteDebug** | Yığındaki uygulamaya bağlanır (`localhost:5005`). Önce `.env`'de `APP_JAVA_OPTS` satırını aç ve `docker compose up -d app`. Sunucu için önce `ssh -L 5005:127.0.0.1:5005 <sunucu>`. |
| **LiveBackend** | Son çare: bu makinedeki backend'i sunucunun veritabanı ve Redis'iyle başlatır (`.env`'de `LIVE_SSH`). Sunucu adını yazarak onaylarsın. **Canlı veriye yazar.** |
| **LiveBackendDebug** | LiveBackend'e bağlanır (`localhost:5006`). |

Ayrıntı ve uyarılar: [README → Canlı veriyle debug](../README.md#canlı-veriyle-debug-son-çare). Diğer komutlar (E2E, yalnız backend build vb.): [README](../README.md#build-komutları).
