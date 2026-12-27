# 📄 Dosya Yolu: EDITIONS.md
# 📌 Amac: UniZip Community ve Pro edition kaynak, lisans ve dagitim sinirlarini tanimlamak
# 📌 Modul - FileType
# Version: 1.0.0
# Aciklama: Public Community kodu ile ayri dagitilan ticari Pro bileşenlerini birbirinden ayirir
Bagimli Oldugu Katman: Config

# UniZip Community ve Pro Edition Politikasi

## Community Edition

Bu public repository UniZip Community Edition kaynak agacidir.

- TurkuazLabs'in hak sahibi oldugu Community kaynak kodunda varsayilan lisans Mozilla Public License 2.0 (MPL-2.0); kapsam [LICENSING.md](LICENSING.md) dosyasinda tanimlidir.
- Onceki Apache-2.0 haklari korunur; orijinal lisans ve bildirimler `LICENSES/` altindadir.
- MPL kapsamindaki Community kodu MPL-2.0 kosullarina uygun olarak kullanilabilir, degistirilebilir ve dagitilabilir.
- Ticari kullanim ve bagimsiz modul entegrasyonu MPL-2.0 kosullarina tabidir; dagitilan MPL kapsami kaynaklarin haklari korunur.
- Ucuncu taraf kutuphane, veri modeli, font, ikon veya diger harici bileşenler kendi lisans kosullarini korur.

## Pro Edition

UniZip Pro Edition Community repository'sinin icinde yer alan ikinci bir lisans modu degildir.

- Pro kaynak kodu public Community repository'sinde tutulmaz.
- Pro moduller, ticari servisler, ozel entegrasyonlar, lisans/entitlement kurallari ve Pro'ya ozel dagitimlar ayri private repository, package veya servisler uzerinden saglanabilir.
- Pro bileşenleri ayri ticari lisans, EULA, abonelik veya sozlesme kosullarina tabidir.
- MPL-2.0 ve onceki Apache-2.0 ile verilen Community haklari, ayri dagitilan Pro kaynak kodu, Pro paketleri veya Pro servisleri icin lisans hakki vermez.
- Pro bileşenlerinin Community koduna baglanmasi veya Community API'lerini kullanmasi, Pro bileşenlerinin lisansini otomatik olarak MPL-2.0 yapmaz; MPL kapsamindaki dosyalar kendi lisansini korur.

## Repository Siniri

Public Community repository'sine su icerikler eklenmez:

- Pro kaynak kodu
- Private API anahtarlari ve signing key'leri
- Musteriye ozel gizli entegrasyonlar
- Ticari lisans dosyalari veya private entitlement policy'leri
- Secret, token, credential veya production private endpoint bilgileri

Community ile Pro arasindaki ortak entegrasyon noktalarinda yalnizca public interface, contract veya adaptor tanimlari bulunabilir.

## Marka ve Urun Adlari

MPL-2.0 ve Apache-2.0, TurkuazLabs veya UniZip adlari, logolari ve diger marka/urun kimlikleri icin genel bir marka lisansi vermez.

## Lisans Dosyalari

- Community: `LICENSE` (MPL-2.0), `LICENSING.md` (kapsam)
- Onceki Apache-2.0 lisans ve attribution: `LICENSES/`
- Attribution: `NOTICE`
- Edition siniri: `EDITIONS.md`
- Pro: Pro dagitimi ile birlikte verilen ayri ticari lisans veya sozlesme
