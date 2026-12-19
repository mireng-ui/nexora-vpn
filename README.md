# NEXORA VPN

Android VPN-клиент на ядре sing-box. Поддерживает ключи VLESS (TCP, WS, gRPC, HTTP, HTTPUpgrade; TLS и Reality) и Hysteria2 / Hysteria v1.

## Как добавить сервер

- «Из буфера» — скопируй ключ `vless://…`, `hysteria2://…` (`hy2://…`) или несколько ключей и нажми кнопку.
- «Подписка» — вставь https-ссылку на подписку.
- «Файл» — текстовый файл со ссылками, по одной в строке.

## Сборка

GitHub Actions сам собирает ядро sing-box (libbox.aar) и APK. Первая сборка занимает 10–20 минут, потом ядро берётся из кэша.
APK лежит в Actions → запуск → Artifacts → NEXORA-APK.

## Не поддерживается

xhttp/splithttp, порт-хоппинг Hysteria2, trojan, shadowsocks, QR-коды.
