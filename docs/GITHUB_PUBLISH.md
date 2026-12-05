# Mevcut çalışmayı GitHub'a gönderme

Bu rehber **bilgisayardaki PowerShell terminali** içindir. Cloud Shell başka bir dosya sistemi/checkout'tur; orada yapılmış deployment yerel Git değişikliklerini otomatik commit etmez.

## Kontrol edilen başlangıç durumu

- Repo: `https://github.com/ec4tes/earthquake-notification-system.git` (`origin`).
- Çalışılan branch: `feature/complete-earthquake-check-orchestration`.
- Branch'in [PR #51](https://github.com/ec4tes/earthquake-notification-system/pull/51) kaydı `MERGED`; hedefi `main`.
- Kontrol anında yerel HEAD `78e5de5`, uzak `main`in bir commit gerisindeydi.
- Yeni Cloud Run/Malatya değişiklikleri ve belgeler henüz commit edilmemişti.

Bu çalışma için kullanılan branch: **`feature/cloud-run-malatya-production`**. Bu ad hem deployment hem kod/test değişikliklerini kapsar. Branch oluşturma ve push adımları aşağıda tekrarlanabilir biçimde verilmiştir; mevcut branch'i yeniden oluşturma.

Her komutun başarıyla tamamlandığını görmeden sonraki aşamaya geçme. Özellikle merge çatışması veya test hatası varsa push aşamasına geçilmez.

## 1. Mevcut değişiklikleri koruyarak branch aç

```powershell
Set-Location 'C:\Users\Emir\Desktop\earthquake-notification'
git status --short
git switch -c feature/cloud-run-malatya-production
```

Bu işlem mevcut çalışma ağacındaki değişiklikleri yeni branch'e taşır; dosyaları silmez. Yeni branch'i oluşturmak için önce `main`e geçmek veya `reset --hard` kullanmak gerekmez.

Branch zaten mevcutsa `-c` komutunu zorlamayın. `git branch --show-current` / `git branch --list` ile durumu kontrol edin; bu çalışmanın branch'i olduğundan emin olun. Normal akışta `force push` gerekmez.

## 2. Testleri çalıştır

```powershell
.\mvnw.cmd clean verify
python -m unittest discover -s scripts/tests -v
```

Hazırlık sırasında Java sonucu 180 test / 0 hata / 2 emulator testi skipped, Python sonucu 6 başarılı testti. Atlanan emulator testlerini PR'da geçmiş olarak işaretlemeyin. Biçim hatası varsa `spotless:apply`, sonra tekrar `clean verify` çalıştırılır.

## 3. İlgili dosyaları stage et ve incele

```powershell
git add -- README.md .env.example .gitattributes .gitignore .dockerignore Dockerfile pom.xml deploy docs scripts src
git diff --cached --stat
git diff --cached --check
git diff --cached
```

Son komutun pager'ından `q` ile çıkılır. Liste mevcut işin dosyalarını kapsar; sonradan eklenmiş ilgisiz değişiklik varsa commit'e dahil edilmemelidir.

Kontrol:

- `.env` ve gerçek bot token/Chat ID bulunmamalı.
- JSON service account key, PEM/private key veya credential dosyası bulunmamalı.
- `target/`, ZIP, JAR, `.idea/`, Python cache veya `image-reference.txt` dahil olmamalı.
- Proje/servis/secret **adları** ve image digest'leri gerçek secret değerleriyle karıştırılmamalı.

Yanlışlıkla stage edilen dosyayı, çalışma kopyasını silmeden çıkarmak için:

```powershell
git restore --staged -- DOSYA_YOLU
```

`DOSYA_YOLU` bir placeholder'dır. Secret daha önce commit edilmişse yalnızca ignore etmek yetmez; ilgili credential iptal/rotate edilmeli ve geçmiş ayrıca değerlendirilmelidir.

## 4. Commit oluştur

```powershell
git commit -m "feat: deploy Malatya earthquake monitoring to Cloud Run"
```

Bu commit yalnızca README değişikliği değildir: Docker, environment, mesafe bantları, testler, cloud scriptleri ve rehberler de kapsamdadır.

## 5. Güncel main'i al ve birleştir

Önce değişikliklerin commit edilmiş olması, merge sırasında çalışma dosyalarının korunmasını kolaylaştırır.

```powershell
git fetch origin
git merge --no-edit origin/main
```

`Already up to date` normaldir. Çatışma varsa `git status` ile dosyaları gör; çözüp stage etmeden/merge'i tamamlamadan devam etme. Merge'i iptal etmek için `git merge --abort` kullanılabilir; önceki aşamadaki commit korunur. Uzak branch geçmişini yeniden yazmaya veya `--force` kullanmaya gerek yoktur.

Main'den yeni kod geldiyse testleri tekrar çalıştır. Son kontrol:

```powershell
git status --short
git diff --stat origin/main...HEAD
```

Beklenti: çalışma ağacı temiz ve diff yalnızca amaçlanan değişiklikler.

## 6. Branch'i push et

```powershell
git push -u origin feature/cloud-run-malatya-production
```

Bu komut branch'i GitHub'a gönderir; `main`i değiştirmez. İleride aynı branch'e yeni commit eklenirse yalnızca `git push` yeterlidir.

## 7. Pull Request aç

GitHub CLI kurulu ve oturum açık ise:

```powershell
gh pr create --web --base main --head feature/cloud-run-malatya-production --title "Deploy Malatya earthquake monitoring to Cloud Run"
```

Alternatif: GitHub repo sayfasında **Compare & pull request**, base `main`, compare `feature/cloud-run-malatya-production`.

PR açıklamasında şu bilgileri kullan:

```markdown
## Description

Uygulama Cloud Run'da prod profili, runtime service account ve Secret Manager
referanslarıyla çalışacak şekilde containerize edildi. Malatya bildirim politikası
4.5–6.0 için 150 km, 6.0–7.0 için 300 km, 7.0+ için 400 km olarak yapılandırıldı.
AFAD base URL'si yönlendirme yerine güncel servis adresini kullanıyor.

README, deployment/IAM/Scheduler rehberleri ve tek TEST mesajı gönderen, secret
değerlerini yazdırmayan operatör scripti eklendi.

## Related Issue

Refs #26, #27, #28, #37.

## Testing

- Maven clean verify: 180 test, 0 hata, 2 emulator testi skipped; Spotless başarılı.
- Python operatör scripti: 6 çevrimdışı test başarılı; gerçek mesaj gönderilmedi.
- Cloud Run yetkili health 200, anonim health/job 403.
- Runtime ADC ile yazılmış Firestore job belgesi doğrulandı.
- OIDC Scheduler'dan üç ardışık 200 ve boş aday job sonuçları doğrulandı.

## Limitations

Gerçek Telegram teslimi, canlı aday idempotency testi, emulator testlerinin
çalıştırılması, 24 saat gözlem, bütçe/alarmlar ve CI/CD henüz tamamlanmadı.
```

Test sonucunu PR açma anındaki gerçek sonuca göre güncelle. İlgili issue'ların bütün kabul kriterleri bitmeden `Closes` ile otomatik kapatma kullanma.

## Push ile deployment farklıdır

GitHub Actions CI/CD henüz yok. Branch push/PR merge **Cloud Run'ı otomatik deploy etmez**. README veya operatör scripti değişikliği için Cloud Run image'ını yeniden build etmeye gerek yoktur. Uygulama kodu değiştiğinde test → image build/push → digest ile deployment akışı ayrıca uygulanır.

Mevcut production revision, daha önce build edilen uygulamayı çalıştırıyor. Cloud Shell'deki eski ZIP ile yerel repo aynı anda otomatik senkronize değildir; sonraki deployment'ta güncel AFAD environment dosyasını kullan.
