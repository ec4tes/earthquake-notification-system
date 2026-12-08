# CI/CD ve Workload Identity Federation

Workflow: [ci-cd.yml](../.github/workflows/ci-cd.yml). PR ve main push Java 21,
Maven cache, Spotless, unit/HTTP testleri, gerçek yerel Firestore Emulator,
uçtan uca orkestrasyon, JaCoCo kapsama eşikleri ve JAR build çalıştırır.
JUnit XML/HTML ve JaCoCo raporları 7 gün tutulur. Emulator testlerinin atlanması CI'ı
başarısız yapar. Hiçbir test production Firestore veya gerçek Telegram'a bağlanmaz.

## Güven modeli

- Verify job: yalnızca contents:read; cloud credential yok.
- Deploy job: verify başarılıysa, yalnızca main, production environment;
  contents:read + id-token:write.
- Action'lar resmi repository'lerden doğrulanmış commit SHA'larına sabitlenmiştir.
- Credential alınmadan önce Docker build yapılır; image'e credential dosyası girmez.
- WIF şartları numeric repository ID, owner ID, main ref, production subject ve
  bu workflow yoluyla sınırlıdır. Fork/PR token'ı deployment hesabına dönüşemez.
- Uzun ömürlü JSON service account key oluşturulmaz.
- PR koşuları iptal edilebilir; production deployment'ları seri çalışır ve yarıda
  otomatik iptal edilmez. GitHub concurrency tüm ara push'ların sırayla dağıtılacağını
  garanti etmez; en yeni bekleyen koşu önceki bekleyen koşunun yerini alabilir.

## Tek seferlik GCP kurulumu

Cloud Shell'de bu branch'in dosyalarıyla:

```bash
bash scripts/setup-github-wif.sh
```

Script mevcut pool/provider'ı listeler; yoksa oluşturur. Aynı isimli provider varsa
yalnızca bu repository/main/production şartlarıyla günceller. Runtime veya Scheduler
izinlerini genişletmez. Deployer'ın aday revision health kontrolü için sadece ilgili
Cloud Run servisinde Invoker izni eklenir. Mevcut repository Writer, runtime SA User
ve servis Developer izinleri korunur. WIF yayılımı birkaç dakika sürebilir.

GitHub environment adı `production`; deployment branch policy yalnızca `main`.
Environment variable'ları (secret değildir):

| Ad | Değer |
| --- | --- |
| GCP_PROJECT_ID | earthquake-notification-516615 |
| GCP_REGION | europe-west1 |
| GCP_DEPLOYER_SERVICE_ACCOUNT | earthquake-deployer@earthquake-notification-516615.iam.gserviceaccount.com |
| GCP_WORKLOAD_IDENTITY_PROVIDER | projects/90915086474/locations/global/workloadIdentityPools/github-production/providers/github |

Telegram token/Chat ID GitHub'a kopyalanmaz; runtime Secret Manager version 2 kullanır.

### OIDC subject uyumu — 2026-12-08

Repository OIDC API çıktısında `use_immutable_subject=true` ve subject prefix
`repo:ec4tes@115325060/earthquake-notification-system@1317338213` doğrulandı.
Production environment için tam subject bu prefix'e `:environment:production`
eklenmesidir. Eski, yalnızca isim içeren subject ile yazılmış WIF koşulu bu kimliği
kabul etmez. [5 Aralık main koşusu](https://github.com/ec4tes/earthquake-notification-system/actions/runs/47564250368)
test/build sonrası auth adımında `rejected by the attribute condition` ile durdu;
bu koşu yeni revision dağıtmadı.

Kurulum scripti immutable subject'i bekleyecek şekilde düzeltildi. GCP provider'ın
mevcut attributeCondition değeri okunup güncellenmeli; repository dosyasını merge
etmek GCP trust policy'yi kendiliğinden değiştirmez. Owner/repo ID, main, production
ve workflow şartları korunur. Subject kontrolünü kaldırmayın veya wildcard'a çevirmeyin.
GCP düzeltmesi doğrulandıktan sonra yalnızca başarısız deployment job'u yeniden
çalıştırılabilir; başarılı verify job'unun yeniden çalışması gerekmez.

Kaynak: [GitHub immutable subject claims](https://docs.github.com/en/actions/reference/security/oidc#immutable-subject-claims).

### Aday revision sonrası doğrulama — 2026-12-08

Operatör provider'ın immutable subject koşuluyla `ACTIVE` olduğunu doğruladı.
Main koşusunun yalnızca başarısız job'u yeniden çalıştırıldığında WIF auth ve image
push geçti. `earthquake-notification-00003-tuq` revision'ı Ready oldu; servis çıktısında
trafik %100 `earthquake-notification-00002-ppm` üzerinde kaldı. Bu, yeni uygulamanın
başlayabildiğini ve başarısız rollout sırasında eski revision'ın korunduğunu gösterir;
uçtan uca deployment veya adayın yetkili health kontrolünün başarılı olduğunu göstermez.

Eski script alt adım hatasını tek genel mesajla kapattığından kesin hata nedeni
mevcut CI logundan belirlenemedi. Workflow artık health için ID token'ı ayrı bir
`google-github-actions/auth` adımında `token_format: id_token` ile üretir.
Audience canlı servisin `status.url` değeridir; `id_token_include_email: true`
kullanılır. Token yalnızca deployment adımına `HEALTH_ID_TOKEN` environment değeri
olarak aktarılır; komuta, image'e veya repository'ye yazılmaz. CI'da token eksikse
script CLI token üretimine dönmez ve trafik taşımaz. Bu değişiklik mevcut WIF
Workload Identity User ve servis düzeyindeki Invoker izinlerini kullanır; ek rol vermez.

Script her aşamanın adını, başarısızlıkta yalnızca statik hata türünü veya sayısal
HTTP/CLI kodunu raporlar. Dış hata metni, stderr ve Authorization header yazılmaz.
`PREVIOUS_TRAFFIC_PRESERVED` ancak servis tekrar okunup önceki trafik doğrulandıysa
üretilir. `TRAFFIC_UNKNOWN_REQUIRES_OPERATOR_REVIEW` veya
`TRAFFIC_REQUIRES_OPERATOR_REVIEW` durumunda trafik operatör tarafından kontrol
edilmelidir; rollback komutunun hatası başarılı geri dönüş gibi sunulmaz.

Kaynak: [Google auth action ID token örneği](https://github.com/google-github-actions/auth/blob/main/docs/EXAMPLES.md#generating-an-id-token-jwt).

## Deployment ve başarısızlık

1. Test edilen commit Docker build edilir, commit SHA tag'iyle push edilir ve digest
   çözümlenir. Mutable latest kullanılmaz.
2. [deploy_cloud_run.py](../scripts/deploy_cloud_run.py) mevcut servisin IAM'ini ve
   tek revision'a %100 trafik gittiğini doğrular. Public binding veya IAM check kapalıysa durur.
3. Aynı runtime/prod/secret sürüm 2, min 0/max 1, 1 CPU/512 MiB, request-based ve
   timeout 120 s ile **no-traffic** aday revision oluşturur.
4. Tagged aday health endpoint'ini OIDC ile doğrular. Deprem job'u veya Telegram mesajı
   tetiklemez. Auth audience canonical service URL'dir, tagged URL değildir.
5. Sadece health UP sonrası aday revision'a %100 trafik verir. Promotion hatası olursa
   önceki revision'a döner; sonuç ayrıca okunarak doğrulanır.

Başarısız startup/health halinde eski revision trafik almaya devam eder. Bu davranış
operatör scriptinin mock testlerinde doğrulanır; gerçek Cloud Run başarısız revision
deneyi ayrıca kabul kaydı gerektirir. Eski image ve secret sürümleri rollback için
korunmalıdır. CI'da gerçek başarılı deployment görülmeden #35 tamamlandı sayılmaz.

## Yerel doğrulama

`./mvnw verify` Java testleri/format/kapsamayı çalıştırır; emulator yoksa emulator
testleri atlanır. Tam CI eşdeğeri Linux, Java 21 ve Python 3 ile:

```bash
bash scripts/ci-verify.sh
```

Emulator sadece 127.0.0.1:8080 ve `demo-earthquake-notification` projesini kullanır.
Resmi emulator JAR'ı sürüm ve SHA-256 ile sabitlenmiştir. Testler benzersiz belge
isimleri kullanıp kendi kayıtlarını siler; production credential gerekmez.

Kapsama eşikleri sınıf bazındadır: filtreler, Haversine ve karar motorunda en az
%90 line / %80 branch; orkestrasyonda %85 line / %70 branch. Toplam yüzdeyle kritik
bir sınıfın eksikleri gizlenmez. Kapsama oranı bütün hata türlerinin kanıtı değildir;
zorunlu senaryolar ayrı testlerde bulunur.

Kaynak: [Google auth action](https://github.com/google-github-actions/auth),
[Cloud Run no-traffic](https://docs.cloud.google.com/sdk/gcloud/reference/run/deploy),
[Firestore Emulator](https://firebase.google.com/docs/emulator-suite/connect_firestore),
[JaCoCo kuralları](https://www.jacoco.org/jacoco/trunk/doc/check-mojo.html).
