# AFAD API Contract

## Amaç

Bu doküman, uygulamanın kullanacağı AFAD deprem API sözleşmesini tanımlar.

Amaç; endpoint, istek parametreleri, tarih formatı, response alanları ve hata
davranışlarıyla ilgili varsayımları uygulama kodundan önce açıkça belirlemektir.

Otomatik testler canlı AFAD servisine bağımlı olmayacak ve yerel örnek JSON
dosyaları kullanacaktır.

## Resmi Endpoint

Kullanılacak resmi AFAD Event Web Service endpoint'i:

```text
https://servisnet.afad.gov.tr/apigateway/deprem/apiv2/event/filter
```

2026-12-04 kontrolünde eski `deprem.afad.gov.tr/apiv2/event/filter` adresi
gövdesi boş HTTP `302` yanıtıyla yeni adrese yönlendirdi. Yeni adres `limit=1`
ile HTTP `200` ve JSON döndürdü. Uygulama doğrudan yeni adresi kullanmalıdır:
`AFAD_BASE_URL=https://servisnet.afad.gov.tr/apigateway/deprem`.
İstemci buna `/apiv2/event/filter` yolunu ekler.

Kaynak: [AFAD resmi servis belgesi](https://deprem.afad.gov.tr/event-service).
