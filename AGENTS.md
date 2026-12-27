<!--
Dosya Yolu: REPO_ROOT/AGENTS.md
Amac: UniZip icin aktif DevStandards v3.0.0 kurallari
Modul - Documentation Markdown
Version: 3.0.0
Aciklama: Surumlu merkezi kaynaga sabitlenmis proje kontrati
Bagimli Oldugu Katman: Documentation
-->

# UniZip - Project Agent Contract

**Source:** https://github.com/TurkuazSoft/DevStandards/tree/72f6f642128fa29ec9a68b18881e9aa225739c9d
**Standard:** BURAK DEV STANDARD v3.0.0, active, commit `72f6f642128fa29ec9a68b18881e9aa225739c9d`.
**Platform:** Java archive tools, profile `platforms/java.md`.
**Project roadmap:** Mevcut README, CONTRIBUTING, docs ve issue/PR.

## Uygulama

- Once repo, aktif branch/PR, mevcut kaynak ve CI durumunu kontrol et. "Devam et" son dogrulanmis noktadan ilerlemek demektir.
- Calisan davranisi, guvenligi ve kullanici degisikliklerini koru; kapsam disi refactor ve onaysiz release yok.
- Mantiksal Controller -> Service -> Repository/Model is/veri sinirini koru; Tool/Adapter harici erisim, View arayuz, Language lokalizasyon katmanidir; framework native dizin yapisini koru.
- Teknik dosyalarda yorum destekleniyorsa Dosya Yolu, Amac, Modul - FileType, Version, Aciklama ve Bagimli Oldugu Katman ustverisini kullan; JSON/binary formatini bozma; gercek mutlak yol bilinmiyorsa REPO_ROOT/goreli-yol.
- Magic string, hard-coded config/secret, token veya kisi verisi loguna izin verme.
- Build, test, contract/integration ve smoke sonuclarini ayri dogrula. Test edilmemis PASS raporlama. Artifact production release degildir.
- Guvenilmeyen fork PR kodunu kisisel self-hosted CI'da calistirma.
- Merkezi repo private olabilir; erisim yoksa bu yerel temel kurallar baglayicidir. Yeni standartlar ayri kontrollu PR ile uygulanir.

## Java archive tools

ZIP stream safety, corruption/roundtrip test, Java desktop and extension contracts.

## Kaynak lisansi

- Proje sahibi tarafindan onaylanan MPL-2.0 kaynak kapsami `LICENSE` ve `LICENSING.md` dosyalarinda tanimlidir. Yeni/degisen kapsamdaki kaynaklarda uygun SPDX bildirimi kullan; mevcut ucuncu taraf ve onceki lisans haklarini koru. Private/Pro, marka, veri veya dis materyali otomatik yeniden lisanslama. Dagitimda exact kaynak, lisans/NOTICE ve paket kanitini dogrula.
