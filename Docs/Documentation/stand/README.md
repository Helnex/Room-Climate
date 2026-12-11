# Отчёты о стенде

Стенд — стационарный ПК с сервером RoomClimate в Docker и Raspberry Pi с датчиком DHT22
в одной сети (`192.168.1.12:8000`). Тот же сервер открыт снаружи:
[https://api.climate-room.online](https://api.climate-room.online).

Отчёты написали авторы соответствующих частей. В репозиторий файлы добавляют они сами.

| Файл | Автор | О чём отчёт |
|---|---|---|
| `stand-server-kryuchkov.docx` | Крючков К.П. | Подключение Raspberry Pi к серверу: Docker на стационарном ПК, сеть, токен устройства, приём телеметрии, проверка генератора на стенде |
| `stand-collector-khabarova.docx` | Хабарова А.А. | Подготовка Raspberry Pi и сборщик DHT22: образ системы, подключение датчика к GPIO, служба `roomclimate-collector`, проверки `test_collector.py` |

Код, к которому относятся отчёты: [`roomclimate/server`](../../../roomclimate/server) и
[`roomclimate/collector`](../../../roomclimate/collector). Чек-лист перед демонстрацией —
[Stand-Checklist.md](../Stand-Checklist.md).
