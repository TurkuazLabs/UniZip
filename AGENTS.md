<!--
Dosya Yolu: REPO_ROOT/AGENTS.md
Amac: UniZip icin aktif DevStandards v3.6.0 kurallari
Modul - Documentation Markdown
Version: 3.6.0
Aciklama: Surumlu merkezi kaynaga sabitlenmis proje kontrati
Bagimli Oldugu Katman: Documentation
-->

# UniZip - Project Agent Contract

**Source:** https://github.com/TurkuazSoft/DevStandards/tree/95f9ea8361a83fe71d93b470db725437115c9476
**Standard:** BURAK DEV STANDARD v3.6.0, active, commit `95f9ea8361a83fe71d93b470db725437115c9476`.
**Platform:** Java 21/Maven desktop, OpenCart 3.x/PHP extension, Python ve Linux/Bash build araclari.
**Project roadmap:** Mevcut README.md, docs ve issue/PR.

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

## v3.6.0 pinli kontratlar

- [Core](https://github.com/TurkuazSoft/DevStandards/blob/95f9ea8361a83fe71d93b470db725437115c9476/standards/00-core.md), [Scope / Flow](https://github.com/TurkuazSoft/DevStandards/blob/95f9ea8361a83fe71d93b470db725437115c9476/standards/scope-control.md), [Git workflow](https://github.com/TurkuazSoft/DevStandards/blob/95f9ea8361a83fe71d93b470db725437115c9476/standards/git-workflow.md), [Security](https://github.com/TurkuazSoft/DevStandards/blob/95f9ea8361a83fe71d93b470db725437115c9476/standards/security.md), [Testing / CI](https://github.com/TurkuazSoft/DevStandards/blob/95f9ea8361a83fe71d93b470db725437115c9476/standards/testing-ci.md).
- [Architecture](https://github.com/TurkuazSoft/DevStandards/blob/95f9ea8361a83fe71d93b470db725437115c9476/standards/architecture.md), [Portable paths](https://github.com/TurkuazSoft/DevStandards/blob/95f9ea8361a83fe71d93b470db725437115c9476/standards/portable-paths.md), [Code Map](https://github.com/TurkuazSoft/DevStandards/blob/95f9ea8361a83fe71d93b470db725437115c9476/standards/code-annotations.md), [Documentation lifecycle](https://github.com/TurkuazSoft/DevStandards/blob/95f9ea8361a83fe71d93b470db725437115c9476/standards/documentation-lifecycle.md), [Agent orchestration](https://github.com/TurkuazSoft/DevStandards/blob/95f9ea8361a83fe71d93b470db725437115c9476/standards/agent-orchestration.md).
- [Theme](https://github.com/TurkuazSoft/DevStandards/blob/95f9ea8361a83fe71d93b470db725437115c9476/standards/theming.md), [UI/UX](https://github.com/TurkuazSoft/DevStandards/blob/95f9ea8361a83fe71d93b470db725437115c9476/standards/ui-ux.md), [Installer](https://github.com/TurkuazSoft/DevStandards/blob/95f9ea8361a83fe71d93b470db725437115c9476/standards/installer-distribution.md), [Platform acceptance](https://github.com/TurkuazSoft/DevStandards/blob/95f9ea8361a83fe71d93b470db725437115c9476/platforms/README.md), [Compliance](https://github.com/TurkuazSoft/DevStandards/blob/95f9ea8361a83fe71d93b470db725437115c9476/standards/compliance.md).
- Platform profilleri: [Java](https://github.com/TurkuazSoft/DevStandards/blob/95f9ea8361a83fe71d93b470db725437115c9476/platforms/java.md), [OpenCart 3](https://github.com/TurkuazSoft/DevStandards/blob/95f9ea8361a83fe71d93b470db725437115c9476/platforms/opencart-3.md), [PHP](https://github.com/TurkuazSoft/DevStandards/blob/95f9ea8361a83fe71d93b470db725437115c9476/platforms/php.md), [Python](https://github.com/TurkuazSoft/DevStandards/blob/95f9ea8361a83fe71d93b470db725437115c9476/platforms/python.md), [Linux/Bash](https://github.com/TurkuazSoft/DevStandards/blob/95f9ea8361a83fe71d93b470db725437115c9476/platforms/linux-bash.md). PowerShell degisikliklerinde [PowerShell](https://github.com/TurkuazSoft/DevStandards/blob/95f9ea8361a83fe71d93b470db725437115c9476/platforms/powershell.md) de uygulanir.

## Proje siniri ve kabul kapilari

- Kanonik desktop girisi mevcut Java uygulamasi; build `mvn clean verify`. Tek archive core korunur. Yeni paralel launcher/motor veya Pro kaynak kopyasi olusturulmaz.
- OpenCart 3.x native extension yapisi korunur. `python scripts/build-opencart-extension.py` ile paket; PHP lint, ZIP icinden install.xml parser/metadata ve gercek OpenCart kurulum, refresh ve DB round-trip ayri kanitlanir. Hedef patch surumu dogrulanmadan destek iddiasi yok.
- Desktop kabul: ZIP roundtrip, bozuk arsiv, traversal/symlink, veri kaybi ve overwrite regresyonu; mevcut GUI, Explorer ve gercek Windows smoke ayri raporlanir.
- UI degisikliklerinde merkezi uc tema ve auto kontrati, UTF-8 dil, kalici tercih, focus/klavye/DPI ve gercek render testi hedeflenir; mevcut tercihler korunur. Bu belge tema implementasyonu veya uyum kaniti degildir.
- Installer: mevcut paketleme korunur; TurkuazInstaller pilot PR #10, gercek install/upgrade/uninstall ve migration kaniti olmadan production secimi degismez. Alternatif installer veya release otomatik olusturulmaz.
- BURAK-REPO-001: repo `TurkuazLabs/UniZip`, ID `1393779127`, hedef ref/HEAD/yetki her yazma oncesi ve sonrasi dogrulanir. Local worktree erisimi yoksa UNKNOWN. Force push ve onaysiz merge/release yasak.
- BURAK-FLOW-001: GOAL/ACCEPTANCE/BLOCKERS ve kanonik giris PR kaydinda tutulur; iliskili degisiklikler anlamli paketlerde, odakli test ve son aday CI ile ilerler. Artifact upload FAIL ayri tutulur, test sonucunu veya release kapisini degistirmez.
- BURAK-SEC-001: dis action SHA pinleri, minimum izin, runner izolasyonu, secret/dependency/license taramasi ve paket SBOM/provenance teslim SHA ile degerlendirilir. UNKNOWN veya NOT RUN asla PASS degildir.

Bu adoption yalniz yerel kural belgesidir; mevcut workflow, uygulama, installer ve release davranisi degismez. Uygulama ve CI uyumu sonraki kontrollu PR'larda gercek kanitla degerlendirilir.
