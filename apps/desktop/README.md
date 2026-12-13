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

UniZip, OpenCart 3.x Turkuaz Entitlement API ile email/sifre girisi yapar. Sifre saklanmaz; token ve cihaz bilgisi `userdata/license.yml` icinde tutulur.

## ZIP guvenlik gelistirme adayi (yayinlanmadi)

Bu dal, mevcut ZIP motorunda listeleme, test, onizleme, secili cikarma ve export sirasinda okunan/atlanan girdileri ayni kaynak limitlerine dahil eder. Varsayilan limitler degismez: 100.000 girdi, girdi basina 1 GiB ve islem basina 4 GiB acilan veri. Limitler nedeniyle bir islem durabilir; daha once basariyla cikarilan dosyalar otomatik geri alinmaz.

Yeni ZIP olusturma kaynak/hedef cakismasini ve kaynak klasoru icinde hedefi reddeder; ayni hedef klasorunde gecici dosya kullanir ve yalniz tamamlanan ZIP'i atomik tasir. Atomik tasimayi desteklemeyen dosya sistemi icin guvensiz fallback yoktur. Mevcut ZIP ekleme, silme, yeniden adlandirma ve dosya guncelleme islemleri de gecici arsivi atomik tasir; merkezi dizin ve okuma limitleri kontrol edilir. Eksik kaynak, kendi arsivini ekleme ve bos klasorle overwrite reddedilir. Kayit bulunmayan silme orijinal baytlari korur. Bu koruma tam metadata korumasi, eszamanli dis yazarlara karsi kilit veya butun arsiv icin tam transaction iddiasi degildir. Gelistirme adayi yayinlanmamistir.

## Format Destek Durumu

| Format | Listele | Cikar | Test | Ekle | Sil | Rename | Edit Save-Back |
| --- | --- | --- | --- | --- | --- | --- | --- |
| ZIP | Var | Var | Var | Var | Var | Var | Var |
| 7Z | Engine bekleniyor | Engine bekleniyor | Engine bekleniyor | Yok | Yok | Yok | Yok |
| RAR | Engine bekleniyor | Engine bekleniyor | Engine bekleniyor | Yok | Yok | Yok | Yok |
| TAR/GZ | Engine bekleniyor | Engine bekleniyor | Engine bekleniyor | Yok | Yok | Yok | Yok |

### ZIP mutation local/central consistency (gelistirme adayi)

Mevcut ZIP degistirme islemleri ve staged cikti icin central inventory ile local stream isim, method, CRC, compressed/uncompressed boyut ve entry sayisi eslesmesi zorunludur. Tekrar eden normalize isimler reddedilir. Tarama mevcut extraction budget ile sinirlidir; yeni staged icerik de bu limitlerden gecmelidir. Bu on kontrol ve son kontrol ek okuma/decompression maliyeti getirir. ZIP yapisinin tum offset/overlap ve trailing-data semantigini veya eszamanli dis dosya degisikliklerini tamamen dogrulamaz. Bozuk/uyumsuz arsivlerde mevcut dosya degistirilmez.
