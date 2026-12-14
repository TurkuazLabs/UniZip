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
  "refresh_token": "...",
  "offline_grace_days": 7,
  "expires_at": "2099-01-01T00:00:00+00:00"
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

## P0.11.13 - Token scope ve lifecycle (aday)

GOAL: validate/logout islemlerini token hash, device, project, store ve entitlement/customer eslesmesiyle sinirlamak. Store kimligi request body yerine config_store_id'den gelir; eksik project_code mevcut UNIZIP varsayilanina duser. Validate lookup + touch MyISAM alias table lock altinda serilestirilir; duplicate aktif token sonucu reddedilir. Logout tek joined UPDATE ile sadece ilgili tokeni iptal eder; token rotation sonrasi eski token yeni oturumu iptal edemez. DB hatasinda success donulmez. ACCEPTANCE: scope, ambiguous token, touch failure, lock release SQL fixture ve mevcut CI. NON-GOALS: schema migration, duplicate deletion, release. BLOCKERS: gercek MySQL/MariaDB multi-connection test, lock privileges, response delivery race (validation karari lock birakildiktan sonra iptal olabilir), legacy duplicates ve order revocation politikasi. Fixture SQL sirasi gercek DB kaniti degildir.

## P0.11.14 - Siparis kaynakli lisans gecerliligi (aday)

GOAL: iptal edilen veya artik izinli durumda olmayan siparisin yeni aktivasyon ve online validate ile lisans uretmesini engellemek. Mevcut admin order_status_ids allowlist tek politika kaynagidir; status ID varsayilmaz. Aktivasyon ve validate mevcut entitlement/device lock setine order ve order_product READ lock ekler; ayni order/customer/store/product ve pozitif quantity, guncel izinli order status ile dogrulanir. Bos allowlist fail-closed. Logout iptalden sonra da calisir. Kayit silinmez ve status kalici degistirilmez; siparis tekrar izinli olursa mevcut entitlement expiry/status kurallari uygulanir. ACCEPTANCE: order lock/scope, ineligible order, bos allowlist, logout regresyon fixture ve mevcut CI. NON-GOALS: return tablosundan otomatik refund cikarimi, partial refund policy, game delivery, yeni endpoint, schema migration, release. BLOCKERS: iade durumunun admin allowlist disina tasinmasi gerekir; sadece return kaydi olmasi iptal kaniti degildir. Gercek MySQL/MariaDB multi-connection ve LOCK TABLES privilege testi, duplicate legacy device audit ve offline cache revocation gecikmesi aciktir.

## P0.11.15 - Cihaz kimligi ve token uretimi (aday)

GOAL: mukerrer legacy cihaz kimliklerinin login/validate icin belirsiz yetki olusturmasini engellemek; lisans request alanlarini DB erisimi oncesi dogrulamak. Ayni entitlement/device_id icin LIMIT 2 sorgusu mevcut lock altinda birden fazla kaydi reddeder; token farkli olsa da validate reddedilir. Kayit silinmez, otomatik birlestirme yapilmaz. Logout scoped token iptalini korur. Token ve refresh token yalniz random_bytes(32) ile uretilir; guvensiz fallback yoktur. Mevcut eski tokenlar icin yeni hex format zorunlu tutulmaz. Login/validate/logout string tip, UTF-8 ve byte limitleri uygular; password trim edilmez, diger alanlarda control char reddedilir. NON-GOALS: oyun endpoint degisikligi, DB migration, refund policy, release. BLOCKERS: gercek DB concurrency/privilege, legacy duplicate repair politikasi, HTTP body boyut ve JSON content-type/duplicate-key dogrulamasi, rate limiting. ACCEPTANCE: duplicate activation/validation, invalid field fixture, CSPRNG format ve mevcut CI; fixture gercek DB concurrency kaniti degildir.

## P0.11.16 - Gercek DB integration gate (aday)

GOAL: SQL stub ile yakalanamayan MyISAM lock/alias ve concurrency hatalarini gercek MariaDB uzerinde dogrulamak. Mevcut OpenCart CI job icinde disposable MariaDB 10.11 service, mysqli ve mevcut admin install schema kullanilir; order tablolarinin yalniz ilgili kolonlari InnoDB fixture olarak kurulur. Ayri PHP process/connection'lar stdin barrier ile ayni tek-slot entitlement'i aktive etmeye calisir. Sonuc ve persist edilen cihaz sayisi dogrulanir. Token rotation, stale logout, store/project/device scope, inactive reactivation, order cancel/restore, quantity, expiry ve duplicate device regresyonlari test edilir. Fixture loopback, sabit disposable DB adi/kullanici, explicit opt-in ve bos schema kontrolu ile sinirlanir. NON-GOALS: production DB, migration, gercek OpenCart HTTP runtime veya release. BLOCKERS: yeni CI sonucu, MySQL ayri surum matrisi, production lock privilege ve performance, HTTP body/rate limiting. MariaDB image 10.11 minor kanalina sabitlenmistir; digest ve supply-chain pinleme ayri gerekliliktir.

### P0.11.16.1 - CI fixture ad cakismasi

Run 49387878052: PHP 8.3 readline extension'i case-insensitive global function readLine ile cakisti; MariaDB service ve PHP setup basarili, DB assertion'lari baslamadan fatal exit 255 oldu. Commit 4752a7a readWorkerLine adina gecti. Fixture helper isimleri ayrica fixture prefix'i ile izole edilir. PHP lint kapsamina tests dizini de eklenir. Uygulama model/controller ve DB semasi degismez; gercek DB acceptance yeniden CI ile dogrulanmalidir.

### P0.11.16 - Dogrulama sonucu

Commit e77b23a, CI 49388318646: MariaDB license lifecycle integration PASS, OpenCart smoke PASS, Java 159 toplam / 157 pass / 2 skipped. Bu gercek izole MariaDB kanitidir; production kurulum kabul testi degildir.

## P0.11.17 - Lisans HTTP request siniri (aday)

GOAL: login/validate/logout raw body 16 KiB limit, POST ve JSON/form content type kontrolu; duplicate decoded key, nested/non-string JSON, malformed/trailing body ve duplicate form field reddi. Flat string contract icin JSON string tokenlari PHP json_decode ile cozulur. Raw body bozuksa PHP post fallback yoktur. Form-urlencoded eski istemciler korunur; multipart/GET/text/plain kabul edilmez. Body ve Bearer token beraber verilirse eslesmelidir. JSON response no-store. NON-GOALS: game pending/deliver request parser degisikligi, rate limiting, reverse proxy limits, release. BLOCKERS: yeni CI, gercek HTTP SAPI/proxy test, web server body limit ve rate limiting. PHP okuyucu en fazla 16385 byte okur; web server/PHP tarafinda onceden buffer edilen istek icin altyapi limiti ayrica gereklidir.
