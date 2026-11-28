# Yol Haritası (Roadmap)

> Yalnız **kalan işler**. Mevcut sistem: [ARCHITECTURE.md](ARCHITECTURE.md) · kararlar ve gerekçeleri: [DECISIONS.md](DECISIONS.md) · aktif epik planları: [`plans/`](plans/). Ticket numarası yok — geliştirici kendi `SF-NN` etiketini verir.

## Mevcut durum (2026-11-29)

Çekirdek tamam ve prod'a hazır: schema-per-tenant, iki fazlı şirket kaydı, JWT + Redis refresh auth, RBAC, audit/login/request log (90 gün saklama), plan/modül sistemi, Projects & Tasks + Notes + Custom App Builder, platform konsolu + servis hesapları, kullanıcı yaşam döngüsü (mail), E2E, tek-config prod stack (Traefik TLS, [K-62](DECISIONS.md#k-62)), açık/koyu tema ve mobil tablolar ([K-54](DECISIONS.md#k-54)). Spring Boot 4.2, Vitest 5, commit'lenmiş npm lock + Dependabot ([K-60](DECISIONS.md#k-60)).

## Kalan işler

### Ertelenen teknik işler (tek tek, onayla — plan: [`plans/prod-ready.md`](plans/prod-ready.md) Faz D)
- [ ] Mimari kayıt notları: açılıştaki tenant başına işler (migration/modül sync/RBAC seed) için ayrı migration job eşiği · K-36'ya "ilk prod tenant'ından sonra migration birleştirme yok" · RISK: `search_path` ↔ PgBouncer transaction pooling
- [ ] `t_request_logs` index sadeleştirmesi (yeni tenant migration — önce sor, RISK-16)
- [ ] TypeScript 7 · Java 25 (bilinçli ertelendi; yeniden değerlendirilecek)
- [ ] Koşullu: büyük dosya bölme (`UserService`, `DataTable`) ilgili özellik işiyle; kalan 7 `set-state-in-effect` uyarısı

### Built-in modüller
- [ ] **Warehouse:** ürün/depo/stok kalemi/stok hareketi (IN/OUT/TRANSFER) + minimum stok uyarısı
- [ ] **Logistics:** sevkiyat/araç/sürücü/rota + durum makinesi (CREATED → IN_TRANSIT → DELIVERED)

### Hardening & operasyon
- [ ] K-29 bildirim altyapısı (in-app kanal bağımsız; mail için `@Async` yerine transactional outbox önerisi)
- [ ] K-30 activity feed (audit log'dan türetme + i18n şablonları)
- [ ] K-27 artıkları (düşük öncelik): onay akışı (`t_pending_actions`), anomali tespiti
- [ ] OpenTelemetry tracing
- [ ] Pepper rotasyon runbook'u
- [ ] Deploy otomasyonu (GHCR publish var; sunucuya rollout manuel)

### K-45 sonraki artışlar (taahhütsüz)
- [ ] Proje görünüm sekmeleri (CustomAppView DSL'i Task/Note listelerine)
- [ ] Talep-kapılı `t_links` polymorphic bağlantı katmanı (kuralları K-45'te dondurulmuş)

### Billing (K-16 finansal taraf)
- [ ] Ödeme sağlayıcı (Stripe vs iyzico) + webhook
- [ ] Plan yükseltme/düşürme (soft-block limit) + fatura + 14 gün PRO deneme
- [ ] Platform dashboard (MRR, churn, tenant istatistikleri) + tenant arşivleme (K-22)

### Ürün kararı bekleyen
- [ ] Şifre karmaşıklık politikası (tüm test/bootstrap şifrelerini değiştirir)

## Bilinçli ertelenen / iptal (tekrar tartışılmaz)

MapStruct (manuel `toResponse`) · `t_sessions_log` (K-28) · `PermissionCacheService` (yetkiler JWT'de) · `PasswordEncodingListener` · TaskDecorator (RISK-10 — ilk `@Async` tüketiciyle) · OAuth2 sosyal giriş / WebSocket-SSE / S3-MinIO / LDAP-SSO / mikroservis · FORMULA property tipi (K-15) · sürükle-bırak + ifade editörü (K-42) · ABAC görünürlük + WYSIWYG + tsvector arama (K-44) · dashboard / stat kartları (K-54 amend 2)
