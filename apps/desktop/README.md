<!--
Dosya Yolu: REPO_ROOT/apps/desktop/README.md
Amac: Desktop kurulum, test, lisans ve guncelleme bilgisi
Modul - Markdown
Version: 0.3.1
Aciklama: Java 21 desktop ve etkin lisans durumu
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

UniZip, OpenCart 3.x Turkuaz Entitlement API ile email/sifre girisi yapar. Sifre saklanmaz; token ve cihaz bilgisi `userdata/license.yml` icinde tutulur.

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

### Update indirme yetki kontrolu

Guncelleme teklifi kalici paid yetki degildir. Paket indirmeden once mevcut source policy yeniden cozulur; manifest kanali artik izinli degilse indirme baslamaz ve kullanici yeniden kontrol eder. Community config icindeki `priority` degeri stable fallback uretir; public beta gibi diger kanallar korunur. Bu aday manifestin sunucu tarafinda imzalanmasini veya indirme endpoint'inde kimlik dogrulamasini saglamaz; ticari dosya erisimi sunucu tarafinda da uygulanmalidir. Mevcut HTTPS, paket boyutu ve SHA-256 kontrolleri degismez.

Guncelleme dosyalari benzersiz gecici dosyada SHA-256/boyut kontrolunden sonra atomik olarak hedefe alinir. Atomik move desteklenmezse mevcut hedef korunarak islem reddedilir. Manifest dosya adi tek guvenli basename'e indirgenir. Repository varsayilan userdata yolu degismez; izole entegrasyon testi icin explicit dizin constructor'i eklenir. Eszamanli filesystem degisiklikleri, ust dizin junction'lari ve sunucu imzasi ayri guvenlik sinirlaridir.
