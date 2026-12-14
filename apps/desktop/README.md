<!--
Dosya Yolu: REPO_ROOT/apps/desktop/README.md
Amac: Desktop kurulum, test, lisans ve guncelleme bilgisi
Modul - Markdown
Version: 0.3.1
Aciklama: Java 21 desktop gelistirme ve ZIP davranisi
Bagimli Oldugu Katman: Documentation
-->

# UniZip Community v0.3.1

## Bu Surumde

- Acilista token varsa lisans online dogrulanir.
- Baglanti yoksa son basarili dogrulama ve offline grace suresi kullanilir.
- Feature gate altyapisi Community/Pro ozelliklerini merkezi yonetir.
- Stable kanal guncellemeleri acilista arka planda kontrol edilir.
- `UpdateSourcePolicyService` public portu ile edition-bagimsiz kanal secimi desteklenir.
- Alternatif kanal manifest adresleri `{channel}` template uzerinden fail-closed cozulur.
- Yeni surum varsa indirme onayi gosterilir.
- Indirilen paket boyut ve SHA-256 ile dogrulanir.
- Dogrulanan paket `userdata/updates` klasorune kaydedilir.
- `Yardim > Guncellemeleri Denetle` ile manuel kontrol yapilir.

## Update Sunucusu

Varsayilan manifest:

```text
https://unizip.turkuaz.com/releases/stable/update.yml
```

Ornek manifest:

```text
releases/stable/update.yml.example
```

Gercek manifest olusturma:

```bash
python scripts/generate-update-manifest.py \
  --file dist/UniZip_v0.3.1_portable.zip \
  --version 0.3.1 \
  --download-url https://unizip.turkuaz.com/releases/stable/UniZip_v0.3.1_portable.zip \
  --output dist/update.yml
```

NetBeans testinde farkli manifest kullanmak icin:

```text
-Dunizip.update.manifestUrl=http://localhost:8080/update.yml
```

veya:

```text
UNIZIP_UPDATE_MANIFEST_URL=http://localhost:8080/update.yml
```

HTTP yalnizca `localhost` testinde kabul edilir. Gercek guncelleme adresi HTTPS olmak zorundadir.

## Guvenli Kurulum Siniri

v0.3.1 paketi otomatik kontrol ve guvenli indirme yapar; calisan uygulama dosyalarini kendi uzerine yazmaz. Inno Setup/jpackage tamamlandiginda dogrulanan installer uygulama kapatilarak baslatilacaktir.

## Calistirma

```bash
cd apps/desktop
mvn exec:java
```

## Test ve Paketleme

```bash
cd apps/desktop
mvn clean verify
```

Windows local CI:

```bat
scripts\run-ci-local.bat
```

## Lisans

UniZip, OpenCart 3.x Turkuaz Entitlement API ile email/sifre girisi yapar. Sifre saklanmaz; Windows gelistirme adayinda lisans kaydi `userdata/license.yml` icinde DPAPI ile korunur (P0.11.9).

## ZIP guvenlik gelistirme adayi (yayinlanmadi)

Bu dal, mevcut ZIP motorunda listeleme, test, onizleme, secili cikarma ve export sirasinda okunan/atlanan girdileri ayni kaynak limitlerine dahil eder. Varsayilan limitler degismez: 100.000 girdi, girdi basina 1 GiB ve islem basina 4 GiB acilan veri. Limitler nedeniyle bir islem durabilir; daha once basariyla cikarilan dosyalar otomatik geri alinmaz.

Yeni ZIP olusturma kaynak/hedef cakismasini ve kaynak klasoru icinde hedefi reddeder; ayni hedef klasorunde gecici dosya kullanir ve yalniz tamamlanan ZIP'i atomik tasir. Atomik tasimayi desteklemeyen dosya sistemi icin guvensiz fallback yoktur. Mevcut ZIP ekleme, silme, yeniden adlandirma ve dosya guncelleme islemleri de gecici arsivi atomik tasir; merkezi dizin ve okuma limitleri kontrol edilir. Eksik kaynak, kendi arsivini ekleme ve bos klasorle overwrite reddedilir. Kayit bulunmayan silme orijinal baytlari korur. Bu koruma tam metadata korumasi, eszamanli dis yazarlara karsi kilit veya butun arsiv icin tam transaction iddiasi degildir. Gelistirme adayi yayinlanmamistir.

## Tek launcher lisans kontrati - gelistirme adayi

Community runtime, saklanan edition ile etkin edition'i ayirir. Pro ACTIVE/OFFLINE yalniz token, son kontrol zamani, mevcut grace ve varsa expiry gecerliyken Pro erisimi verir. Gecmis expiry, gecmis grace, gelecekteki son kontrol veya gecersiz durum Community'ye duser. Bos expiry eski suresiz lisans davranisini korur; yeni grace suresi verilmez. Mevcut lisans yenileme akislari kullanilir. HTTP 401/403, API cevabi govdesindeki hak iddialarindan bagimsiz olarak yetki reddi sayilir; 5xx baglanti hatasi akisi korunur. Ana pencere yerel etkin durumu 15 saniyede bir kontrol eder, degisince rozeti ve yetki gorunumunu yeniler; bu timer yeni sunucu istegi gondermez. Bu yerel durum degerlendirmesi imzali telease.v1 dogrulamasi veya sunucu yetkilendirmesinin yerini almaz.

`DesktopRuntimeServices` mevcut tek parametreli constructor'i korur; istege bagli `PaidFeatureAuthorizationService` public portu eklenir. Varsayilan port tum paid istekleri reddeder; gercek authority ancak trusted private dagitimdan enjekte edilir. Port fresh karar icin I/O yapabileceginden EDT disinda cagrilir, pozitif karar cache edilmez. Mevcut Community license UI, update policy ve ZIP yetenekleri degismez. Tek EXE isim degisikligi, private modul kurulumu, GUI identity/session baglama ve Windows migration bu adayda yapilmaz. Mevcut Community arsiv yetenekleri ve public runtime bootstrap korunur.

## Format Destek Durumu

| Format | Listele | Cikar | Test | Ekle | Sil | Rename | Edit Save-Back |
| --- | --- | --- | --- | --- | --- | --- | --- |
| ZIP | Var | Var | Var | Var | Var | Var | Var |
| 7Z | Engine bekleniyor | Engine bekleniyor | Engine bekleniyor | Yok | Yok | Yok | Yok |
| RAR | Engine bekleniyor | Engine bekleniyor | Engine bekleniyor | Yok | Yok | Yok | Yok |
| TAR/GZ | Engine bekleniyor | Engine bekleniyor | Engine bekleniyor | Yok | Yok | Yok | Yok |

### ZIP mutation local/central consistency (gelistirme adayi)

Mevcut ZIP degistirme islemleri ve staged cikti icin central inventory ile local stream isim, method, CRC, compressed/uncompressed boyut ve entry sayisi eslesmesi zorunludur. Tekrar eden normalize isimler reddedilir. Tarama mevcut extraction budget ile sinirlidir; yeni staged icerik de bu limitlerden gecmelidir. Bu on kontrol ve son kontrol ek okuma/decompression maliyeti getirir. ZIP yapisinin tum offset/overlap ve trailing-data semantigini veya eszamanli dis dosya degisikliklerini tamamen dogrulamaz. Bozuk/uyumsuz arsivlerde mevcut dosya degistirilmez.

### Update indirme yetki kontrolu

Guncelleme teklifi kalici paid yetki degildir. Paket indirmeden once mevcut source policy yeniden cozulur; manifest kanali artik izinli degilse indirme baslamaz ve kullanici yeniden kontrol eder. Community config icindeki `priority` degeri stable fallback uretir; public beta gibi diger kanallar korunur. Bu aday manifestin sunucu tarafinda imzalanmasini veya indirme endpoint'inde kimlik dogrulamasini saglamaz; ticari dosya erisimi sunucu tarafinda da uygulanmalidir. Mevcut HTTPS, paket boyutu ve SHA-256 kontrolleri degismez.

Guncelleme dosyalari benzersiz gecici dosyada SHA-256/boyut kontrolunden sonra atomik olarak hedefe alinir. Atomik move desteklenmezse mevcut hedef korunarak islem reddedilir. Manifest dosya adi tek guvenli basename'e indirgenir. Repository varsayilan userdata yolu degismez; izole entegrasyon testi icin explicit dizin constructor'i eklenir. Eszamanli filesystem degisiklikleri, ust dizin junction'lari ve sunucu imzasi ayri guvenlik sinirlaridir.

### Birlesik desktop adayi

Kaynaklar: ZIP PR #14 `ecff232095897948527f04d3fdd8d3dfbc538e94`, Explorer PR #7 `2862633d85a3ee0fc330b45b5923a57cd0dbb74a`, lisans/update PR #15 `a571c63ee75c072f453c2ae878ed4200c23e7b03`. Bu bir release degildir. Explorer `createZipNew` tamamlanan staging dosyasini mevcut no-replace move sozlesmesi ile yayinlar; hedef varsa reddeder. UI'nin mevcut `createZip` atomic replace sozlesmesi korunur. No-replace move icin provider seviyesinde atomiklik veya eszamanli dis yazar yarisi garantisi iddia edilmez. Symlink ve ozel dosya kaynaklari reddedilir. TurkuazInstaller Community 0.2.23 pilotu ayni birlesik kaynaklardan paketlenir; kurulu gercek batch launcher smoke ve payload hash kontrolleri CI kabulune tabidir. Pro pin henuz bu adaya dahil degildir.

### Tek launcher hazirligi: explicit Windows identity

`DesktopRuntimeServices.windowsAssociationIdentity()` composition tarafindan acikca verilebilir. Community factory mevcut UniZip.Archive kimligini kullanir; private runtime legacy Pro kimligini acikca secebilir. Eski bir ve iki argumanli constructor ile FileAssociationService eski constructor executable adina gore fallback davranisini korur. Identity paid feature yetkisi degildir; lisans degisimi Windows kayit kimligini degistirmez. Bu seam henuz tek EXE migration onayi degildir: Applications\\<exe> anahtari ve ortak Explorer menu ownership cakismalari, stable userdata dizini, MSI upgrade ve manuel kabul ayri kapilardir. UserChoice ve mevcut executable adlari degismez.

### Kalici userdata hazirligi (P0.11.2)

Bootstrap bes repository icin ayni userdata kokunu bir kez cozer. `-Dunizip.userDataDirectory=<absolute-directory>` onceliklidir; `UNIZIP_USER_DATA_DIR` environment fallback'tir. Acik ayar mutlak ve filesystem root olmayan dizin olmali; gecersiz ayar sessizce baska konuma dusmez. Ayar yoksa mevcut portable `userdata` (working directory) davranisi aynen kalir. Otomatik veri tasima, silme, ACL degistirme veya Pro signed lease cache relocation yoktur. Izole signed lifecycle smoke dort deployment baslaticisini gercekten calistirir; ortak harici history log'una yazim, her immutable deployment inventory dogrulamasi ve uninstall sonrasi history hash korunmasi zorunludur. Gercek kullanici migration, kurulum/Explorer launcher config ve ortak veri dizini secimi production kapilaridir; iki eszamanli EXE yazicisi icin kilitleme henuz yoktur.

### Explorer shared menu sahipligi (P0.11.3)

Explicit install/repair alti HKCU menu root'una launcher open command tabanli `UniZipOwnerCommand` degerini yazar. Son explicit install menu sahibidir; eski launcher digerinin menu root'larini kaldiramaz. Kaldirma yalniz mevcut launcher ile ayni marker'i tasiyan root'lari siler; eksik/okunamayan/foreign marker ve isaretsiz legacy root korunur. Legacy menu icin explicit repair sonrasi remove gerekir. Status READY icin alti owner marker ve mevcut command kontrolleri gerekir. Bu cooperative ownership, registry ACL veya atomic compare-and-delete degildir; eszamanli dis registry yazari yarisi ve eski binary'nin korumasiz remove davranisi halen aciktir. UserChoice/varsayilan ZIP uygulamasi, ProgID, MSI UUID ve launcher isimleri degismez. Windows testleri yalniz izole HKCU subtree kullanir.

### Kalici userdata atomik yazim (P0.11.4)

Settings, recent archives, legacy license ve update state dosyalari ayni dizinde benzersiz staging dosyasina UTF-8 yazilir, force edilir ve ATOMIC_MOVE + REPLACE_EXISTING ile yayinlanir. Atomik move desteklenmezse hata ile durur; truncate/copy fallback yoktur. Mevcut symlink veya normal olmayan hedef reddedilir. Bu degisiklik yaris halinde kayip guncellemeyi, parent junction/TOCTOU veya elektrik kesintisi sonrasi directory durability'yi garanti etmez. History append, process lock ve eski veri migration ayri kapilardir. Pro signed lease cache degismez.

### Cross-process userdata locks (P0.11.5)

Recent archive add/prune/clear ve history append/clear islemleri ayri kalici `.lock` sidecar dosyalari uzerinde OS file lock ile serilestirilir. Recent read-modify-write tek lock kapsami icindedir; okunamayan dosya sessizce bos listeyle overwrite edilmez. 3 saniyelik acquisition timeout ve interrupt handling vardir; lock silinmez (inode race onlenir). History hata davranisi onceki best-effort sozlesmesidir; timeout log kaybina neden olabilir. Islem kilidi cooperative'dir; eski binary, harici editor, untrusted parent path veya network filesystem icin tam garanti yoktur. Settings snapshot, legacy license stale-session ve update state RMW ayri kapilardir. Iki gercek child JVM ve thread contention regresyonlari CI kabulune tabidir.

### Settings snapshot transaction (P0.11.6)

Settings full save, defaults ve partial UI/theme/language save ayni `settings.yml.lock` OS lock altinda calisir. Partial mutation tek strict UTF-8 snapshot okur; diger alanlar eski schema ile korunur, I/O hatasinda default overwrite olmaz. SettingsService UI-only yolunun diger ayarlari yeniden okuyup full save yapmasi kaldirildi. Full preference form save hala explicit full replacement (last writer wins); eski form snapshot conflict detection yoktur. Bilinmeyen YAML alanlari onceki serializer gibi korunmaz. Legacy license session CAS ve cross-process cache refresh ayri guvenlik kapisidir; network beklerken global lock tutulmayacaktir.

### Legacy lisans oturum CAS (P0.11.7)

`license.yml` mutation ayni OS sidecar lock ile serilestirilir. Network oncesi strict snapshot, sonrasinda SHA-256 byte revision compare-and-save; her write UUID yorumuyla ayni semantik degerlerde de farkli revision uretir. Lock HTTP beklerken tutulmaz. Login/validate/offline sonucu eski revision ise reddedilir; startup offline fallback ayni snapshot'a baglidir. Logout once local token'i temizler, sonra best-effort remote logout yapar; remote cevap yeni local oturumu yazmaz. Endpoint degisimi token/email/refresh verisini sifirlar. State access guncel diskten okur, okunamayan state Community olur. Bu cooperative CAS eski binary/harici editor veya remote server session invalidation race'ini kapsamaz; offline signed Pro lease mekanizmasi degismez. Legacy cache hala plaintext ve unsigned; transport/provenance, malformed schema ve secret storage ayri kapilardir.

### Lisans transport guvenligi (P0.11.8 - ilk paket)

Production lisans istemcisi yalniz HTTPS kabul eder; userinfo, fragment, gecersiz host/port ve tanimsiz query reddedilir. OpenCart route/login/validate/logout sozlesmesi korunur. HTTP redirect takip edilmez, TLS dogrulama hatasi offline grace olayi olarak siniflandirilmaz. Gecersiz endpoint kaydi mevcut oturumu degistirmez. Sentetik concurrency testleri sadece package-private 127.0.0.1 HTTP fixture kullanir; production constructor HTTP kabul etmez. Trust store ve hostname dogrulamasi Java varsayilanidir; certificate pinning eklenmedi. Yerel plaintext token, signed entitlement ve remote session race bu pakette degismez. GOAL: kimlik bilgilerinin guvensiz transport ile gonderilmesini engellemek; ACCEPTANCE: endpoint negatif testleri, OpenCart route uyumu, CAS regresyonu; BLOCKERS: OS secret store migration ve gercek TLS entegrasyon testi; NON-GOALS: yeni API/launcher veya release.

### Yerel lisans record korumasi (P0.11.9 - gelistirme adayi)

Windows current-user DPAPI (CRYPTPROTECT_UI_FORBIDDEN, machine scope yok) ile tum legacy lisans kaydi tek versioned `dpapi-v1` envelope icinde saklanir. JNA platform 5.19.0 Maven runtime dependency olarak sabitlenir; mevcut dependency:copy-dependencies paket akisi korunur. Kayit eski plaintext credential/Pro state iceriyorsa ayni license.yml.lock altinda guncel baytlar tekrar okunur ve atomik olarak migrate edilir; basarisiz koruma eski dosyayi degistirmez ve load Community'ye duser. Yeni Windows yazimlarinin tamami korunur; Windows disinda credential/Pro persist reddedilir, bos Community state calismaya devam eder. Bilinmeyen, bozuk, duplicate veya mixed envelope fail-closed; otomatik overwrite/reset yoktur. Yeni format eski binary tarafindan okunamaz; ortak userdata kullanan eski binary ile paralel calisma/rollback ve baska Windows profiline tasima oncesi tekrar giris ve kontrollu migration gerekir. DPAPI ayni Windows kullanicisi olarak calisan zararli kod veya kullanici tarafindan uretilen sahte entitlement'a karsi server signature degildir; eski disk kopyalari guvenli silinmez, signed Pro lease ve server oturumlari degismez. Windows disi secure store, bozuk kayit icin explicit recovery UX, gercek profil/cross-user testleri, dependency SCA/SBOM ve private Pro paket uyumu acik kapilardir. GOAL: mevcut lisans akisini koruyarak credential'lari disk uzerinde korumak; ACCEPTANCE: gercek DPAPI roundtrip, migration, hata korumasi, CAS regresyonu; NON-GOALS: yeni giris noktasi, release veya server authority degisikligi.

### Lisans kaydi alan dogrulamasi (P0.11.9.1)

GOAL: bozuk veya kesilmis legacy/DPAPI kaydinin varsayilan grace veya suresiz Pro yetkisine donusmesini engellemek. Mevcut LicenseRepository snapshot/load ve migration akisi korunur. Pro kaydinda status, last_checked_at, expires_at ve offline_grace_days alanlari zorunludur; tanimsiz/bos status, gecersiz zaman ve pozitif olmayan/gecersiz grace reddedilir. Acikca bos expiry eski suresiz lisans semantigini korur. Hatali kayit load ile Community olur, orijinal dosya migrate/overwrite edilmez. ACCEPTANCE: legacy ve decrypted fixture icin dokuz negatif durum ve bos expiry uyumlulugu, mevcut DPAPI/CAS regresyonlari. NON-GOALS: yeni UI/CLI, server yetki modelinin degistirilmesi veya release. BLOCKERS: gercek Windows profil migration/recovery, API response schema dogrulamasi ve signed entitlement ayri kapilardir; yeni aday CI ile dogrulanmalidir.

### Lisans recovery login (P0.11.10 - gelistirme adayi)

Mevcut lisans dialog Login islemi explicit yeni oturum talebidir. Eski DPAPI envelope baska Windows profilinde acilamiyor, bozuk veya UTF-8 degilse bile normal login yapilabilir; eski kayit okunup yetki olarak kullanilmaz. Login oncesi regular file exact byte revision (SHA-256) alinir; provider yoksa veya dosya okunamiyorsa network baslamaz. Yalniz basarili ve bos olmayan token iceren sunucu yanitindan sonra ayni revision altinda atomik replacement yapilir. Reddedilen/eksik tokenli login, geciken cevap, koruma veya storage hatasi orijinal kaydi korur. Basarili yeni login eski yerel kaydin tamamini (bilinmeyen envelope dahil) degistirir; gizli veri iceren ek recovery backup uretilmez. Bu otomatik reset veya eski kaydi decrypt etme degildir. Eski binary yeni envelope'u okuyamaz; downgrade icin eski plaintext'i geri cikaran arac yoktur. Private Pro signed lease, cross-user native test, server session race ve kullanici kabul testi halen ayri kapilardir. GOAL: mevcut Login ile unreadable state recovery; ACCEPTANCE: exact-byte CAS, negative login, successful recovery, nonregular path; NON-GOALS: yeni menu veya release.

### Runtime paid feature authority baglantisi (P0.11.11 - gelistirme adayi)

Mevcut DesktopRuntimeServices.paidFeatureAuthorizationService portu MainApp composition noktasindan FeatureGateService'e aktarilir. Legacy local LicenseState (DPAPI dahil) paid feature icin yetki kaynagi degildir. Eski FeatureGateService(LicenseService) constructor binary signature korunur ancak paid karar deny-all olur. Community feature'lar authority cagrisi yapmaz; null feature reddedilir. Paid karar sadece EDT disinda fresh olarak alinir, exception halinde deny olur, positive cache yoktur. Mevcut update source policy trusted runtime sozlesmesi degismez; priority update akisi halen o policy'nin online/signed lease kararina baglidir. Bu degisiklik public runtime siniridir, imzali lease verifier veya GUI login ile private identity baglantisi uygulamasi degildir. UI legacy lisans rozeti bilgi amaclidir. Private runtime adapter/pin ve gercek cross-edition acceptance ayri kapilardir. GOAL: legacy local cache'in paid yetki yerine gecmesini engellemek; ACCEPTANCE: deny default, revocation, EDT, Community compatibility, hata reddi; NON-GOALS: yeni authority, API, launcher veya release.

### Lisans API JSON sozlesmesi (P0.11.11 - gelistirme adayi)

GOAL: regex ile JSON icinden baglamsiz hak okunmasini ve hatali bitis/grace alanlarinin yeni yetkiye donusmesini engellemek. Mevcut LicenseApiTool login/validate/logout akisi korunur. Jackson Core 2.23.1 sabit dependency ile tek root object, duplicate ve trailing token kontrolu, parser nesting/string/number sinirlari uygulanir. Basarili login/validate icin boolean success, bilinen edition/status, gecerli ISO timestamp ve pozitif integer grace zorunludur; login token zorunlu, validate token donmeyebilir, logout minimal cevap kabul eder. Varsa project_code ve Pro entitlement_type OpenCart sozlesmesi ile eslesir. 401/403 ve 5xx ayrimi korunur; malformed cevap yeni cache yetkisi veya offline grace baslatmaz. Mevcut onceki gecerli cache suresi degismez. Parser hatasi credential veya raw body loglamaz. Request JSON escaping de parser kutuphanesinin encoder'i ile yapilir. 64 Ki karakter parser limiti HTTP transport bellek limiti degildir. ACCEPTANCE: negatif response schema, login/validate/logout ve mevcut race fixture testleri. NON-GOALS: yeni endpoint, signed authority, server session veya release. BLOCKERS: yeni dependency SCA/SBOM, gerçek OpenCart deployment testi, transport body byte limiti ve yeni CI.

### Paid karar local session lifecycle guard (P0.11.12 - ilk paket)

Mevcut FeatureGateService paid action yolunda authority cagrisi oncesi local session snapshot alir. Token yoksa, device fingerprint eslesmiyorsa, local status ACTIVE/OFFLINE degilse veya endpoint policy gecersizse paid karar reddedilir. Legacy edition paid hakki vermez; explicit trusted authority yine zorunludur. Pozitif karar sonrasi exact byte revision ve device tekrar kontrol edilir. Logout, account/endpoint change, concurrent validation veya bozuk kayit halinde stale karar reddedilir; ag I/O lock altinda yapilmaz. Community akisi degismez. Bu guard in-flight stale karar korumasidir; daha sonra baslayan action veya dis runtime cache icin account equivalence kaniti degildir. OpenCart legacy login token'i ayri identity issuer'a aktarilmaz. Private signed entitlement adapter'in gercek account/issuer binding'i, legacy priority update source policy ve cross-process offline cache invalidation henuz ayri kapilardir. GOAL: local session degisiminde stale paid karari reddetmek; ACCEPTANCE: signed-out, device/status mismatch, account/logout race, Community edition ve explicit authority regresyonlari; NON-GOALS: yeni identity issuer, UI veya release.

### P0.11.13 - Paid update lifecycle guard ve identity kontrat siniri

GOAL: priority manifest ve package akisinin mevcut FeatureGateService kontrolunu atlamasini engellemek. MainApp/StartupController girisleri korunur. Priority source tek basina yetki degildir: manifest icin fresh paid authority + local session revision gerekir, yoksa stable source kullanilir. Priority download oncesi ve staging commit oncesi fresh authority, kanal ve ilk session revision kontrol edilir. Ret halinde partial temizlenir; eski target korunur. Community ve public beta akisi degismez. Eski harici runtime sadece update policy enjekte ediyorsa bu adayda priority kullanamaz; explicit trusted paid adapter gereklidir. Bu bilincli fail-closed uyumluluk degisikligidir, yayinlanan eski surumler degistirilmez.

Identity contract incelemesi: OpenCart legacy session opaque token ve local device fingerprint kullanir; merkezi entitlement canonical issuer/subject ve registered public-key device identity gerektirir. Email, legacy customer ID veya local fingerprint tek basina ayni hesabi/cihazi kanitlamaz. Legacy token ayri issuer'a gonderilmez. Server-verified identity exchange/link ve device registration kontrati olmadan ortak identity olusturulmaz. Signed offline lease subject binding, private adapter ve trusted key/cache lifecycle dogrulamasi acik kapilardir; mevcut public authority portu trusted adapter varsayar ve kendi basina account equivalence kaniti degildir. In-flight network request geri alinamaz ve son kontrol sonrasi kucuk TOCTOU kalir; server-side authenticated artifact authorization zorunludur. ACCEPTANCE: deny before network/disk, synthetic approved download, mid-download revocation cleanup ve stable regresyon. NON-GOALS: yeni login endpoint, yeni issuer, private repo yazimi, release.

### P0.11.14 - Legacy device isolation ve merkezi identity teslim kapisi

GOAL: okunabilir local lisans kaydi farkli legacy device fingerprint'e aitse mevcut cihazda offline Pro gorunumu veya eski credential ile validate/logout istegi olusturmamak. Mevcut LicenseService localView, startup, offline, endpoint no-op ve online validate yollarinda device mismatch reddedilir. LocalView Community/INVALID ve bos credential/email dondurur; orijinal kayit explicit login/logout/endpoint degisikligine kadar korunur. Foreign-device logout yalniz local clear yapar. Login/validate yanitindan sonra current device tekrar kontrol edilir. DPAPI readable olmasi device proof degildir. ACCEPTANCE: okunabilir foreign fixture ile zero network, original bytes korunumu, local logout, basarisiz/basarili explicit login ve mevcut stale response testleri.

Merkezi identity teslim kapisi: legacy device fingerprint ile registered public-key identity birbirinin yerine kullanilmaz; issuer/subject/registered device baglantisi server-verified olmadan paid session veya offline lease transfer edilmez. Private runtime account-bound lease, key trust, session revocation ve device proof-of-possession kendi testleriyle dogrulanmalidir. Public core bu asamada yeni issuer/token exchange endpointi, private adapter veya signed lease verifier olusturmaz. Device fixture gercek cross-profile/OS migration kaniti degildir. NON-GOALS: private repo degisikligi, merkezi server deployment, release.

### P0.11.15 - Session-bound paid adapter kontrati

GOAL: ayri authority'nin eski account/session kararini yeni local oturuma sessizce uygulamasini engellemek icin mevcut paid portu session-aware hale getirmek. PaidFeatureAuthorizationService tek parametreli metodu binary/source uyumu icin korunur; runtime gate yalniz iki parametreli metodu kullanir, eski unbound adapter default deny olur. Trusted adapter icin sessionBound factory mevcut. PaidSessionContext legacy endpoint/device/token'dan domain-separated length-prefixed SHA-256 local correlation uretir; raw token, refresh token ve email aktarilmaz. Binding ID secret-adjacent local data'dir, loglanmaz veya network'e gonderilmez. Stable token ve endpoint/device degismedikce validation yazimlari binding'i degistirmez; token rotation/new login yeni mapping gerektirir. Ayni token tekrar kullanilirsa binding ayni olabilir; server session generation ve revocation zorunludur. Context canonical subject veya server proof degildir. Adapter server-verified link ve account-bound lease olmadan true donmemelidir; public core adapter'a guvenir, production mapping henuz yoktur. Ayrica credential-bearing legacy kayitta original endpoint/device eksikse fallback ile yeni binding atanmaz, explicit login gerekir. ACCEPTANCE: unbound deny, account/endpoint binding mismatch, stable session, legacy missing fields, existing update/race regresyonlari. NON-GOALS: server exchange endpoint, private runtime implementation, release. BLOCKERS: canonical identity proof, registered device key, trusted offline lease lifecycle, cross-repo candidate integration. No new network protocol.
