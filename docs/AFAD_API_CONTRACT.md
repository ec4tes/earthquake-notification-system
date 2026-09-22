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
https://deprem.afad.gov.tr/apiv2/event/filter