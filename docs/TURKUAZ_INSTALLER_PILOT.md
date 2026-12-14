<!--
Dosya Yolu: REPO_ROOT/docs/TURKUAZ_INSTALLER_PILOT.md
Amac: UniZip TurkuazInstaller pilot ve kabul kaniti
Modul - Markdown
Version: 0.1.10
Aciklama: Pinli surumler, tum payload dogrulamasi ve pilot sinirlari
Bagimli Oldugu Katman: Documentation | Tool | Config
-->

# UniZip TurkuazInstaller pilotu

Bu pilot UniZip Community Desktop `0.3.1` uygulamasini Java 21 runtime
dahil self-contained `jpackage` app-image olarak hazirlar ve
TurkuazInstaller Community `0.2.23`, kaynak revizyonu
`987603a6784d16e5b2f7d1b64b248c03582d199c` ile paketler.

`.github/workflows/turkuaz-installer-pilot.yml` yalniz manuel veya PR
dogrulamasinda calisir. Mevcut portable ZIP release akisini degistirmez,
tag olusturmaz ve GitHub Release yayinlamaz.

## Otomatik dogrulama

- Java 21 Maven verify ve runtime dependency toplama.
- JRE dahil self-contained UniZip Windows app-image.
- Sabit TurkuazInstaller commit ve CLI surum kontrolu.
- `.tzpkg` ve tek dosyali pilot Setup EXE uretimi.
- Gecici dizine gercek `install-local-self` kurulumu.
- JRE dahil her payload dosyasinin kurulum sonrasi boyut ve SHA-256 karsilastirmasi.
- Kurulu gercek `UniZip.exe --batch` ile ZIP olusturma, test, cikarma, roundtrip SHA-256 ve checksum sidecar dogrulama (her komut 60 saniye timeout).
- Bundled runtime `release` metadata'si Java 21 ve JVM DLL kontrolu.
- Kurulu launcher ile ayni ZIP adinda collision korumasi ve hatali checksum icin exit 2.
- Imzasiz setup icin mevcut kurulum ve yabanci dolu klasor hedeflerine yeniden kurulum reddi (exit 1); tam dosya SHA-256/boyut ve alt klasor envanteri degismemeli.
- `uninstall-local` sonrasi her yonetilen payload dosyasinin yoklugunun kontrolu.
- Kaldirma oncesi kurulum kokune ve `userdata` altina yazilan dort sentetik yonetilmeyen dosyanin kaldirma sonrasi byte/SHA-256 korunmasi.
- `UniZip-UserPreservation-SHA256.json`: yalniz sentetik dosya envanteri, gercek kullanici verisi yok.
- `UniZip-Payload-SHA256.json`: goreli dosya adi, byte ve SHA-256 envanteri.
- Setup/paket metadata'sinda kaynak SHA, CI run, byte, mimari ve gercek Rust/Java surumleri.
- CI action commit'leri ve Rust 1.100.0 (onceki basarili pilotta kullanilan surum) sabittir.
- Setup, paket ve metadata SHA-256 artifact'leri.

TurkuazInstaller `0.2.23` sihirbazi uygulama adini `UniZip.exe` giris
noktasindan `UniZip` olarak turetir. Baslat menusunde `UniZip` ve `Kaldir`
ile masaustunde `UniZip` kisayollarini zorunlu olusturur; kaldirmada kendi
kisayollarini guvenli bicimde temizler.

## Sinirlar

Artifact imzasizdir, 14 gun saklanir ve yalniz kontrollu Windows pilotu
icindir. Authenticode/SmartScreen guveni, temiz Windows 10/11 etkileşimli
wizard kabulü ve Explorer entegrasyonu production dagitimdan once ayri
tamamlanmalidir. Mevcut portable ZIP ve update manifest akisi bu pilot
tarafindan degistirilmez.

## Acik kabul kapilari

Onceki PR #16 `a971dcb11bdafd32ed3b0e8a5c9945901e3ecdba` pilot CI 49168827939 PASS: 355 payload dosyasi, kurulu ZIP/checksum roundtrip ve kaldirma. PR #16 `3e1347779ca51317789d4ef18b67ecf63d75877e` pilot CI 49223116347 PASS: 355 payload ve dort sentetik kullanici dosyasi korundu. Yeni aday occupied-target fail-closed testlerini ekler; yeni CI sonucu gereklidir. Gercek kullanici profili, eski surum ustune upgrade, repair, rollback, gercek GUI/SmartScreen ve imza kabul testleri bu smoke testin kapsami disindadir. PR #16 birlesik desktop kaynaklari (ZIP #14, Explorer #7, lisans/update #15) bu pilotun payload'idir. Kurulu batch launcher smoke, interaktif Explorer registry/wizard kabulunun yerine gecmez. 
## Upgrade ve repair siniri

Pinli TurkuazInstaller 0.2.23 `rust/crates/installer-cli/src/main.rs` ve `rust/crates/package-engine/src/unsigned_setup.rs` kontratinda `install-local-self --target NEW_DIRECTORY` mevcut hedefi reddeder. Bu imzasiz CLI icin upgrade/repair taklidi yapilmaz. Imzali `install-bundle` / `install-self` akislari `--trust-store`, `--data-root` ve `--operation install|update|repair|rollback` gerektirir. Bu aday ayni gercek UniZip app-image'i ve farkli marker dosyasi ile iki sentetik paket surumu (0.3.1/0.3.2) hazirlar. Ayri `unizip-lifecycle-test` ID, gecici hedef/data-root ve yalniz bellek ici self-signed CMS test sertifikasi kullanir. Sertifika OS trust store'a eklenmez; DER SHA-256 pinli yerel trust policy kullanilir. Yanlis pin reddi, install, update, bozuk marker verify reddi, repair, rollback, uninstall ve disaridaki sentetik userdata korumasi zorunlu test edilir. Iki surum ayni binary kaynak revizyonudur; gercek onceki release migration veya production publisher signing iddiasi degildir. Test bundle ve private key artifact'a dahil edilmez; yalniz `UniZip-SignedLifecycle-TEST.json` kaniti kalir. Yeni CI sonucu gereklidir. GUI'nin opt-in recoverable replacement yolu bu CLI testine dahil degildir. `signed_update_repair_verified` yalniz tum imzali lifecycle testleri basarili tamamlaninca true olur. Mevcut hedefi silip yeniden kurma veya imza kontrolunu atlama yoktur.

Onceki CI 49285772102 PASS: dolu hedef reddi sirasinda yabanci 1 dosya ve kurulu hedefteki 360 dosya/klasor envanteri degismedi; 355 managed dosya kaldirildi ve 4 sentetik kullanici dosyasi korundu.

## CI exit contract (P0.10.9)

Run 49327151690 gercek Windows logunda 356 dosyali iki sentetik imzali deployment install/update/repair/rollback/uninstall, wrong-pin ve bozuk dosya reddi PASS marker'i uretildi. Pilot da olusturuldu; ancak beklenen son native verify reddinin exit 1 degeri PowerShell workflow'a tasindi, evidence/upload adimlari calismadi. Yeni child pwsh process sinirlari her iki script icin explicit exit 0'i yalniz basarili assertion ve cleanup sonrasinda dondurur; terminating error veya beklenmeyen native exit failure kalir. Evidence gate sekiz zorunlu signed check'i boolean true olarak ve test-only scope'u ayrica dogrular. Yeni tam workflow sonucu beklenir; eski run artifact PASS sayilmaz.
