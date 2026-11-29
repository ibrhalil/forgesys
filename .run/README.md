# IntelliJ çalıştırma yapılandırmaları

IntelliJ'de sağ üstteki çalıştırma listesinde görünürler.

## Günlük geliştirme

| Sıra | Yapılandırma | Ne yapar |
|---|---|---|
| 1 | **Full Build [clean,install]** | Bağımlılıkları günceller, testleri koşar. `git pull` sonrası yeterli, her seferinde şart değil. |
| 2 | **DockerUp** | PostgreSQL, Redis ve Mailpit'i açar. |
| 3 | **ForgeSysApp** | Backend (`:8080`). |
| 4 | **FrontendRun** | Frontend: http://localhost:3000. Tarayıcıda bunu kullan. |

Tenant girişi: `http://<şirket>.localhost:3000/login`

## Sunucuya çıkmadan önce prod denemesi

| Yapılandırma | Ne yapar |
|---|---|
| **LocalProdUp** | Sunucudaki yığının aynısını açar: https://localhost. Kodun Docker imajına bu adımda girer. Tarayıcının sertifika uyarısını geç. |
| **LocalProdDown** | Kapatır. Veriler `infra/local/` altında kalır. |

- Platform konsolu: https://localhost/platform/login (`platform-admin@forgesys.dev` / `change-me-platform-admin`)
- Mailler gerçek SMTP'den gider: ayarlar `infra/local/mail.env`'de (commit edilmez, şablon README'de). Dosya yoksa bu iki yapılandırma çalışmaz.
- Dev ortamıyla aynı anda çalışabilir; dev veritabanına dokunmaz.

Diğer komutlar (E2E, yalnız backend build vb.): [README](../README.md#build-komutları).
