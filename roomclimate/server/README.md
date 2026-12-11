# server

REST API на Linux в Docker.

- **Кобзев Станислав** — черновой сервер: FastAPI, Redis, SQLite, Docker Compose. В этом виде
  стек работает локально (`http://127.0.0.1:8000`), коммит 15.10.
- **Крючков Кирилл** — тот же сервер за пределами одной машины: сеть стенда
  `http://192.168.1.12:8000`, доступ из интернета `https://api.climate-room.online`,
  публикация APK (`/app/roomclimate.apk`). Он же подключал плату к этому серверу.

Приложение со стенда ходит на `https://api.climate-room.online`, если локальный сервер не
найден. В одной сети со стендом плата и телефон используют `http://192.168.1.12:8000`.

Поток: `POST /telemetry` → Redis (`current`, `stream`) → обработчик → SQLite.  
Клиент: `POST /auth/register`, `POST /auth/login`, `GET /telemetry/current`, `GET /telemetry/history`, `GET/PUT /settings`.

Пользователи и сессии лежат в той же SQLite (`users`, `sessions`), отдельная БД не нужна.

## Безопасность

- `GET /telemetry/current`, `GET /telemetry/history`, `GET/PUT /settings`, `GET /auth/me` требуют
  заголовок `Authorization: Bearer <token>` (токен выдают `/auth/register` и `/auth/login`).
- В БД хранится только SHA-256 токена; сессия живёт `SESSION_TTL_DAYS` дней (по умолчанию 30).
- После 10 неудачных попыток входа на один email вход блокируется на 15 минут (ответ 429).
- `POST /telemetry` (плата) защищается общим секретом. Создайте `server/.env`:

  ```text
  INGEST_TOKEN=длинная-случайная-строка
  ```

  Сгенерировать: `python -c "import secrets; print(secrets.token_urlsafe(32))"`.
  Тот же `INGEST_TOKEN` задайте сборщику на Raspberry Pi. Если переменная пустая, сервер
  принимает показания от любого устройства в сети и пишет предупреждение в лог.
- Все ошибки API возвращаются строкой `detail` на русском языке.

```powershell
cd server
docker compose up --build -d
python smoke_test.py
```

Если задан `INGEST_TOKEN`, перед `smoke_test.py` выполните `$env:INGEST_TOKEN="..."` (PowerShell).

API: http://127.0.0.1:8000  
Swagger: http://127.0.0.1:8000/docs  

Остановка: `docker compose down`

## Подключение телефона: Wi‑Fi, раздача интернета, VPN

Приложение само ищет сервер в таком порядке: сохранённый адрес → USB (`127.0.0.1:8000`) →
шлюз сети (компьютер раздаёт интернет) → перебор подсетей Wi‑Fi **и точки доступа телефона**.

| Расклад | Что сделать |
|---|---|
| Телефон и компьютер в одной Wi‑Fi | Ничего, найдётся сам |
| **Телефон раздаёт интернет, компьютер подключён к нему** | Ничего, приложение ищет и в подсети точки доступа |
| Компьютер раздаёт интернет (мобильный хот-спот Windows) | Ничего, сервер = шлюз телефона |
| VPN на компьютере (FlClash, Clash, v2ray …) | Включить в VPN «обход локальной сети» (bypass LAN / private IPs); `network-check.ps1` покажет, уходит ли LAN в туннель |
| VPN на телефоне | Добавить RoomClimate в исключения VPN или включить «обход локальной сети». Если VPN так не умеет — USB |
| Ничего не помогает | USB-кабель: `scripts\usb-connect.ps1` — работает при любом VPN |

Скрипты (из корня репозитория):

```powershell
# диагностика: порт, сети, VPN, брандмауэр, адрес для приложения
powershell -ExecutionPolicy Bypass -File roomclimate\server\scripts\network-check.ps1
# один раз, PowerShell от имени администратора: открыть порт 8000 (раздача = «Общедоступная» сеть)
powershell -ExecutionPolicy Bypass -File roomclimate\server\scripts\open-firewall.ps1
# телефон по USB (adb reverse), после каждого подключения кабеля
powershell -ExecutionPolicy Bypass -File roomclimate\server\scripts\usb-connect.ps1
```

Если на компьютере остались старые контейнеры с тем же именем проекта `server`, запускайте
со своим именем: `docker compose -p roomclimate up -d --build`.

## Платы и датчики: база сервера и миграции

Платы и датчики заводятся в базу **миграциями**, в приложении их только выбирают
(«Новое помещение» → свободная плата, «Добавить датчик» → свободный датчик).

| Таблица | Что хранит |
|---|---|
| `metric_types` | показатели, которые плата шлёт в `POST /telemetry` (`temperature`, `humidity`, `co2`…), название и единица. Показание с неизвестным типом сервер не принимает (422) |
| `sensor_types` + `sensor_type_metrics` | виды датчиков (`climate` = DHT22: температура и влажность, `light`, `co2`, `motion`) и какие показатели они мерят |
| `devices` | платы: `id` = `DEVICE_ID` сборщика, `serial` (номер), `title` («Плата № 0001»), `room_id` |
| `sensor_registry` | датчики: номер, вид, к какой плате привязан (`device_id`, NULL — свободен), название в приложении |
| `sensors` + `measurements` | показания: плата + показатель → значения (как раньше) |

Показания датчика — это показания его платы по показателям его вида: сборщик ничего
не знает про номера датчиков, он шлёт `{"device_id": "pi-1", "readings": [{"type": "light", ...}]}`.

**Добавить датчик или плату:** новый файл `app/migrations/NNN_что_сделано.sql` (номер больше
последнего), например `003_light_sensor.sql`:

```sql
INSERT INTO sensor_registry(serial, sensor_type) VALUES ('0148', 'light');
-- плата:
INSERT OR IGNORE INTO devices(id, name, created_at) VALUES ('pi-4', 'pi-4', strftime('%Y-%m-%dT%H:%M:%S+00:00', 'now'));
UPDATE devices SET serial = '0004', title = 'Плата № 0004', model = 'Raspberry Pi' WHERE id = 'pi-4';
-- новый вид показаний (если датчик меряет то, чего ещё нет):
-- INSERT INTO metric_types(code, name, unit, position) VALUES ('pressure', 'Давление', 'гПа', 6);
```

Применяется сама при перезапуске API (`docker compose -p roomclimate up -d --build`) или вручную:
`docker compose -p roomclimate exec api python -m app.migrate` (`--status` — список применённых).
Каждая миграция — одна транзакция: ошибка в файле откатывает его целиком. Уже применённые
файлы не меняйте — исправление делается следующей миграцией.

**Проверка цепочки без второй Raspberry Pi:** платы `pi-2` и `pi-3` заведены для генератора данных —
`python simulate_collector.py https://<сервер> --device pi-2 --temp 18` (или `collector.py` с
`SENSOR=fake DEVICE_ID=pi-2`). В приложении: «Устройства» → «Добавить помещение» (Склад1 + Плата № 0001,
Склад2 + Плата № 0002) → «Добавить датчик» в каждое → «Показывать на дашборде».

## Аналитика, устройства, экспорт, подключение по QR

Новые эндпоинты (код — `app/extras.py`, расчёты — `app/insights.py`, тесты — `python test_insights.py`):

| Запрос | Что отдаёт |
|---|---|
| `GET /devices` | Платы, когда последний раз присылали данные, `online` (молчит дольше `STALE_AFTER_SECONDS`, по умолчанию 180 с) |
| `GET /telemetry/insights?device_id=pi-1&hours=24` | Комфорт («Комфортно / Сухо / Влажно / Жарко / Холодно»), точка росы, риск плесени, советы, мин/сред/макс за период, состояние порогов |
| `GET /telemetry/export.csv?device_id=pi-1&hours=24` | CSV для Excel (`;`, UTF-8 с BOM, запятая в числах) |
| `GET /connect` | Страница с QR-кодом: телефон сканирует, открывает её и кнопкой передаёт адрес сервера в приложение |

Все, кроме `/connect`, требуют Bearer-токен. В приложении это вкладка **«Устройства»**:
статус плат, климат сейчас, сводка за сутки/неделю, экспорт CSV, уведомление «Датчик молчит».

## Обновление приложения со своего сервера

Приложение само узнаёт о новой версии: при открытии дашборда и из фоновой службы (не чаще раза
в 6 часов) спрашивает `GET /app/latest`. Если номер версии больше установленного — уведомление
«Доступна новая версия» → «Обновить»: APK скачивается с сервера (`/app/roomclimate.apk`,
проверяется SHA-256) и открывается системное окно установки. Вручную: «Настройки» →
«Обновление приложения». Без Google Play Android молча не ставит: один раз нужно разрешить
установку из RoomClimate, дальше — одно нажатие «Обновить» на каждую версию.

- **Номер версии** = число коммитов (`app/build.gradle.kts`), поднимать руками не нужно.
- **Общий ключ подписи** — один на проект, создаётся один раз: `scripts\new-signing-key.ps1`
  (кладёт `signing\` и `keystore.properties` в `android/RoomClimateApp`, в git они не попадают).
  Обновление ставится только поверх версии с тем же ключом — ключ не терять и не пересоздавать.
  Старые сборки (debug, со своим ключом у каждого) нужно один раз удалить и поставить подписанную.
- **Выпустить версию** (после коммита): `scripts\publish-apk.ps1 -Stand kryuc@192.168.1.12`
  — собирает подписанный APK, пишет `app-release/latest.json` и копирует на стенд
  (папка `server/app-release` смонтирована в контейнер API, пересобирать стенд не нужно).
  Текст «что нового» — `-Changes "..."`, иначе последние коммиты.
- **GitHub Actions** собирает подписанный APK при слиянии в main, если в секретах репозитория
  есть `RC_KEYSTORE_BASE64` и `RC_KEYSTORE_PASSWORD` (артефакт `RoomClimate-release-apk`).

## Скрипты стенда (`scripts/`)

| Скрипт | Зачем |
|---|---|
| `start.ps1` | Всё одной командой: Docker Desktop → сборка → ожидание `/health` → диагностика сети → страница QR |
| `network-check.ps1` | Диагностика связи телефон ↔ компьютер |
| `open-firewall.ps1` | Открыть порт 8000 (от администратора, один раз) |
| `usb-connect.ps1` | Телефон по USB (`adb reverse`), при любом VPN |
| `backup.ps1` | Резервная копия SQLite в `server/backups/` (хранит 20 последних); `-Restore файл` — восстановление |

У контейнера `api` есть healthcheck: `docker ps` показывает `healthy`, когда `/health` отвечает `ok`.

## Безопасность и уведомления стенда

| Что | Как устроено |
|---|---|
| Секреты | `scripts/start.ps1` сам создаёт `server/.env` со случайными `INGEST_TOKEN` (пароль платы) и `NTFY_TOPIC` (тема push). Тот же `INGEST_TOKEN` задайте сборщику на Raspberry Pi. `.env` в git не попадает |
| Владельцы плат | Плата, никем не закреплённая, видна всем вошедшим. `POST /devices/{id}/claim` — закрепить за собой; дальше данные видит только владелец и те, кому он дал доступ (`POST /devices/{id}/members {"email"}`). Чужая плата отвечает 404. В приложении: «Устройства» → нажать на плату |
| HTTPS в локальной сети | Сервис `api-tls` (порт 8443) с самоподписанным сертификатом. Приложение получает адрес и отпечаток ключа (pin) через QR-код `/connect` и принимает только этот ключ — трафик, токен и пароль в Wi‑Fi зашифрованы, подмена сервера невозможна. Порт 8000 (HTTP) остаётся для платы |
| Тревоги и push | Сервер сам проверяет пороги с задержкой (`ALERT_DELAY_SECONDS`, 60 с) и гистерезисом (0,5 °C / 2 %) и «датчик молчит»; журнал — `GET /alerts`. Push идут через свой сервер ntfy (порт 8090, без Google): в приложении «Устройства → Push-уведомления (ntfy)» |
| Персональные данные (152-ФЗ) | Политика — `GET /privacy` (ссылка на экране регистрации), удаление аккаунта — «Аккаунт → Удалить аккаунт» (`DELETE /auth/me`) |
| Лимиты | 10 неудачных входов на email за 15 мин, 40 попыток входа/регистрации в минуту с одного IP |

Брандмауэр: `scripts/open-firewall.ps1` (от администратора) открывает порты 8000, 8443 и 8090.

## Автозапуск стенда на компьютере

```powershell
powershell -ExecutionPolicy Bypass -File roomclimate\server\scripts\install-autostart.ps1          # установить
powershell -ExecutionPolicy Bypass -File roomclimate\server\scripts\install-autostart.ps1 -Uninstall  # удалить
```

Задача «RoomClimate stand» в Планировщике заданий: через минуту после входа в Windows
запускает `start.ps1` без пересборки (Docker Desktop → контейнеры → проверка `/health` и сети).
Лог — `server\logs\autostart.log`. Полная проверка стенда —
[`Docs/Documentation/Stand-Checklist.md`](../../Docs/Documentation/Stand-Checklist.md).
Отчёт о подключении платы — в [`Docs/Documentation/stand`](../../Docs/Documentation/stand).