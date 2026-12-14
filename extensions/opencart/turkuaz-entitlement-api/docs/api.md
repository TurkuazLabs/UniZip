<!--
Dosya Yolu: REPO_ROOT/extensions/opencart/turkuaz-entitlement-api/docs/api.md
Amac: Turkuaz Entitlement API sozlesmesi
Modul - Markdown
Version: 0.2.1
Aciklama: UniZip lisans ve oyun teslim endpointleri
Bagimli Oldugu Katman: Controller | Tool | Config
-->

# Login

```http
POST /index.php?route=extension/module/turkuaz_entitlement_api/login
Content-Type: application/json
```

```json
{
  "project_code": "UNIZIP",
  "email": "customer@example.com",
  "password": "secret",
  "device_id": "device-hash",
  "device_name": "Windows PC",
  "app_version": "0.1.59"
}
```

Basarili yanit:

```json
{
  "success": true,
  "edition": "pro",
  "license_status": "active",
  "project_code": "UNIZIP",
  "entitlement_type": "SOFTWARE_LICENSE",
  "entitlement_code": "UNIZIP_PRO",
  "token": "...",
  "refresh_token": "..."
}
```

# Validate

```json
{
  "project_code": "UNIZIP",
  "token": "...",
  "device_id": "device-hash"
}
```

# Ragnar pending

```http
POST /index.php?route=extension/module/turkuaz_entitlement_api/pending
X-Turkuaz-Api-Secret: server-secret
```

```json
{
  "project_code": "RAGNAR",
  "customer_id": 10
}
```

# Ragnar deliver

```json
{
  "project_code": "RAGNAR",
  "entitlement_id": 5,
  "game_account_id": "account-1",
  "character_id": "char-1"
}
```

## P0.11.12 - Sunucu cihaz aktivasyon guvenligi (aday)

GOAL: mevcut login akisi icinde cihaz limitinin yarista asilmasini engellemek. MyISAM tablolarinda entitlement READ + device WRITE table lock altinda guncel status/expiry ve cihaz limiti tekrar kontrol edilir. Pasif cihaz reactivation yeni slot gerektirir; aktif cihaz token yenilemesi gerektirmez. Hata halinde token donulmez, lock finally ile birakilir. Mevcut unique entitlement index ile duplicate-safe upsert kullanilir. DB hesabinda LOCK TABLES yetkisi gereklidir. ACCEPTANCE: controller denial ve SQL ordering fixture; gercek MySQL/MariaDB concurrent test ayri kapidir. NON-GOALS: engine migration, yeni API, release. BLOCKERS: gercek DB privilege/concurrency, legacy duplicate cleanup ve validate/logout scope/race. Eski binary paralel yazimlari garanti kapsaminda degildir.
