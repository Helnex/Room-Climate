# Документация RoomClimate

Паспорт проекта и состав команды — в корневом [README.md](../README.md).

| Папка или файл | Содержание | Лабораторная |
|---|---|---|
| [Documentation/requirements.md](Documentation/requirements.md) | Пользователи, требования, User Story, критерии приёмки, MoSCoW, MVP | № 2 |
| [Documentation/architecture.md](Documentation/architecture.md) | Архитектура, модули, интерфейсы, технологии. Схема — [architecture/](architecture) | № 3 |
| [Documentation/sprints.md](Documentation/sprints.md) | Бэклог, первый спринт, story points, доска задач | № 4 |
| [Documentation/testing.md](Documentation/testing.md) | Тестовые сценарии, сквозной сценарий, спецификации unit-тестов | № 5 |
| [Documentation/ci-cd.md](Documentation/ci-cd.md) | Ветки и pull request, пайплайны GitHub Actions, секреты | № 6 |
| [Documentation/api.md](Documentation/api.md), [api/openapi.yaml](api/openapi.yaml) | Контракт API в OpenAPI 3.0 | № 7 |
| [Documentation/Stand-Checklist.md](Documentation/Stand-Checklist.md) | Чек-лист стенда перед демонстрацией | — |
| [Documentation/stand/](Documentation/stand) | Отчёты о стенде: сервер и плата (Крючков К.), сборщик на Raspberry Pi (Хабарова А.) | — |
| [Reports/](Reports) | Отчёты по лабораторным работам № 1–7 | № 1–7 |
| [QA/](QA) | Чек-листы и отчёты ручной проверки приложения | — |

## Как разложены папки

- `Documentation/` — тексты лабораторных № 2–7 и описание стенда.
- `architecture/` — редактируемая UML-схема (draw.io) и PNG.
- `api/` — `openapi.yaml`, на него ссылается контрактный тест сервера.
- `Reports/lab1` … `Reports/lab7` — отчёт `.docx`, PDF и исходник `.md`.
- `QA/` — проверки, которые делались на телефоне, отдельно от автотестов.
