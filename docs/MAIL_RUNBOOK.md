# Mail Runbook — Kendi VPS'inde Giden Mail (K-53)

> Senaryo: ForgeSys bir domain'in altında çalışır (ör. `BASE_DOMAIN=app.example.com`), mail
> kendi mail sunucunuzdan ya da yönetilen bir sağlayıcıdan (Brevo vb., §5) gider.

## 0. Ön kontroller

- [ ] **Outbound port 25 açık mı?** (birçok VPS sağlayıcısı default kapalı tutar, ticket ile açılır)
  ```bash
  # VPS üzerinde:
  openssl s_client -connect smtp.gmail.com:25 -starttls smtp </dev/null | head -5
  # ya da: timeout 10 bash -c 'cat < /dev/null > /dev/tcp/smtp.gmail.com/25' && echo OPEN
  ```
- [ ] VPS IP'si karalistede mi? https://mxtoolbox.com/blacklists.aspx — temiz değilse o IP'yi kullanma.
- [ ] Domain'inizin DNS paneline erişim (A/TXT kayıtları) + VPS paneline erişim (PTR kaydı).

## 1. Ayrı bir mail subdomain'i seçin (öneri: `mg.<domain>`)

Mevcut domain'de zaten mail akışı olabilir (diğer servisler). Yeni kurulum **izole** olsun —
hep `mg.example.com` örneğiyle:

| Kayıt | Tür | Değer | Amaç |
|-------|-----|-------|------|
| `mg.example.com` | A | `<VPS_IP>` | Mail sunucu hostname'i |
| PTR / rDNS (VPS panelinden) | — | `mg.example.com` | **Kritik**: IP → hostname eşleşmesi; Gmail/Outlook ilk baktığı yer |
| `mg.example.com` | TXT (SPF) | `v=spf1 a:mg.example.com ip4:<VPS_IP> ~all` | Bu subdomain'den kim mail gönderebilir |
| `forgesys._domainkey.mg.example.com` | TXT (DKIM) | kurulumun ürettiği public key | İmza doğrulama (selector: `forgesys`) |
| `_dmarc.mg.example.com` | TXT (DMARC) | `v=DMARC1; p=none; rua=mailto:postmaster@example.com` | Politika izleme — ilk aşamada `p=none` |

> `MAIL_FROM=ForgeSys <no-reply@mg.example.com>` — From domain'i ile DKIM `d=` alanı aynı
> olduğu için alignment tamamdır. `p=none` ile başlayıp mail-tester skoru stabil ≥ 8 olunca
> `quarantine`/`reject`'e geçilir.

## 2. Mail sunucusu (VPS üzerinde)

İki eşdeğer yol; seçim size ait:

- **Hafif yol — düz Postfix** (sadece relay, kutu yok): Postfix + OpenDKIM (veya rspamd).
  `myhostname = mg.example.com`, ForgeSys'e SMTP auth için bir SASL kullanıcı açın.
- **Paket yol — docker-mailserver**: tek container, DKIM key üretimi dahil
  (`docker compose exec mail setup config dkim` → public key'i DNS'e koyun).

Kurulum sonrası zorunlu satır: **587 portuna SMTP AUTH + STARTTLS** (ForgeSys
`MAIL_SMTP_AUTH=true` + `MAIL_SMTP_STARTTLS=true` ile bağlanır).

## 3. Doğrulama (mail-tester)

1. https://www.mail-tester.com adresindeki adresi kopyalayın.
2. ForgeSys'ten oraya bir mail gönderin — en pratik yol: platform konsolu
   `admin.<BASE_DOMAIN>/mail` → **Test gönder** (`POST /api/v1/platform/mail/test-send`,
   `platform:mail:test` yetkisi) veya bir kullanıcının `forgot-password` akışı.
3. Skor ≥ 8 ve "SPF pass + DKIM pass + DMARC pass" görünüyor olmalı. Değilse en sık
   sebep: PTR yok/uyumsuz, SPF'te IP eksik, DKIM key'i DNS'e yanlış kopyalanmış.

## 4. ForgeSys tarafı — sadece ortam değişkenleri (kod değişikliği yok)

### Lokal dev'den gerçek gönderim

`dev` profilinde gönderici şifreye bağlıdır (K-62 amend 6): **mail şifresi varsa gerçek SMTP, yoksa log**.
Profil seçmek ya da IDE run config'ine env yazmak gerekmez. Şifre, Docker yığınının da okuduğu
kök `.env`'e yazılır — IDE'den çalışan backend bu dosyayı dev yaml'daki
`spring.config.import: optional:file:.env[.properties]` ile kendisi okur:

```env
MAIL_PASSWORD=...
```

Backend'i yeniden başlat (`.env` yalnız açılışta okunur); log'da `Mail: real SMTP via mail.aydn.dev:465`
görünür (şifresiz: `Mail: LOG ONLY`). Sunucu varsayılanları `application-dev.yaml`'da: `mail.aydn.dev:465`
(implicit TLS), giriş `forgesys@aydn.dev`. **Tek yer `.env`:** Docker yığını (yerel prod) ve Alertmanager
aynı satırı okur. Dikkat: IDE tarafı `.env`'i `.properties` olarak okur — satırlar düz `ANAHTAR=değer`
olmalı; tırnak (`"..."`) değere dahil olur, `\` kaçış sayılır. Şifrede böyle karakterler varsa şifreyi
`infra/secrets/spring/mail/password` dosyasına yaz (tek satır, düz metin); dosya `.env`'i geçer.
`infra/secrets/` commit'lenmez, `data/` ile birlikte yedeklenir. **Canlı veriyle debug**
(`infra/tools/live-backend.sh`) bunu bilerek kapatır: boş `SPRING_MAIL_PASSWORD` verir (ortam değişkeni
her ikisini de ezer), gerçek kullanıcılara mail gitmez.

Başka sunucu için `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_SMTP_AUTH`, `MAIL_SMTP_SSL`,
`MAIL_SMTP_STARTTLS` env'leriyle değişken değişken geçersiz kılın. Mailpit'te denemek için
(UI: http://localhost:8025; E2E bunu `start-server.mjs`'te kendisi verir) açık `smtp` profili şifre
istemez: `SPRING_PROFILES_ACTIVE=dev,smtp MAIL_HOST=localhost MAIL_PORT=1025 MAIL_SMTP_AUTH=false
MAIL_SMTP_SSL=false MAIL_USERNAME=` (son değer boş).

### Prod deploy'da (`docker-compose.yml`)

Sunucudaki `.env` (REQUIRED bloğundaki mail alanları + isteğe bağlı olanlar):

```env
MAIL_HOST=mg.example.com
MAIL_USERNAME=forgesys
MAIL_PASSWORD=****
# MAIL_FROM=ForgeSys <no-reply@mg.example.com>   # default: ForgeSys <SYSTEM_EMAIL> (K-62 amend 3)
```

- Mail linkleri `https://<tenant>.<BASE_DOMAIN>/...` olarak `BASE_DOMAIN`'den türetilir (ayrı `APP_BASE_URL` girilmez); TLS'i Traefik verir ([K-62](DECISIONS.md#k-62)).
- `MAIL_FROM` SPF/DKIM doğrulanmış domain'le aynı olmalı (yukarıdaki tablo).
- Boş `MAIL_HOST` ile `docker compose up` **bilinçli olarak durur** (sessiz mail kaybı yok).
- **Port 465 (implicit TLS)** — ör. Stalwart'ın yalnız `submissions` dinleyicisi açıksa: `MAIL_PORT=465`,
  `MAIL_SMTP_SSL=true`, `MAIL_SMTP_STARTTLS=false`. Alertmanager 465'te TLS'i kendisi açar
  (`STARTTLS=false` → `smtp_require_tls: false`). Stalwart gibi sunucular gönderen adresi kimliği
  doğrulanmış hesapla eşleştirir: `MAIL_FROM` = `MAIL_USERNAME` adresi olmalı.
- **Yerel prod modu** aynı değişkenleri o makinenin `.env`'inden okur — sunucuya koymadan önce aynı satırları yerelde dene ([K-65](DECISIONS.md#k-65)). Gerçek SMTP hesabı yoksa `.env`'deki Mailpit seçeneği (`.env.example` DEVELOPER MACHINE bloğu).

## 5. Alternatif: yönetilen sağlayıcı (daha az iş, daha iyi ilk deliverability)

Tek bir VPS IP'si yeni/isınmamış olduğu için Gmail ilk günlerde spam'e atabilir. Daha garantili
yol: aynı domain (`mg.example.com`) ile **Brevo** (ücretsiz 300 mail/gün) hesabı — domain
doğrulama DNS kayıtlarını Brevo verir, ForgeSys tarafında yalnızca `MAIL_HOST` vb. Brevo
SMTP değerleri olur. Kendi Postfix'inizle yönetilen sağlayıcı arasında geçiş = sadece `.env`.

## Bakım notları

- DKIM key rotasyonu (6-12 ay) ve DMARC raporlarını (`rua`) düzenli izleyin.
- Bounce yüzdesi yüksek olursa (eski adresler) gönderimi durdurup listeyi temizleyin —
  IP itibarı hızlı düşer, yavaş toparlanır.
- Mailpit **yalnızca geliştirici makinesi** aracıdır (`dev` profili: sunucuda düz `up` onu başlatmaz); E2E onu okur.
