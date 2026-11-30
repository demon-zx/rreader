# Ревью незакоммиченных изменений — ветка `load-books`

Проверены изменения в рабочей копии (15 модифицированных файлов + 11 новых). Тесты, checkstyle и сборка прошли успешно (25 тестов — все pass).

## Замечания

### Документация и имена (правила ревью)
- **`UploadCommitRequest.java:5-11`** — запрос DTO должен именоваться `Api*Request` (правило ревью: «DTO запросов — Api*Request, неизменяемы»). Сейчас это `UploadCommitRequest` (record, неизменяем, но префикс `Api` отсутствует). Рекомендация: переименовать в `ApiUploadCommitRequest`.
- **`ApiUploadPreview.java:17` и `ApiUploadResult.java:7`** — неизменяемые классы, но `getSimilar()` / `getBooks()` возвращают внутренний список без защитного копирования (`List.copyOf`). Конкурентное мутирование такого списка вызывает изменение состояния DTO. Рекомендация — возвращать `List.copyOf(similar)` в геттере.

### Консистентность (тип/имя/размерность)
- **`BookWebUploadService.java:84-95`** — `sanitizeFileName` и обработка типов: код не проверяет пустой `type` после удаления точки (например `file.zip` → `type="ZIP"`; `file` без точки → `type=""` — уже проверяется через `renderFactory.supports("")` / `TYPE_ZIP`). Нужен отдельный контроль, что `extension()` не пустая для файлов без расширения; `upload()` будет выбросить ошибку «Неподдерживаемый формат» без чёткого сообщения — ожидано для таких файлов, так что это лишь замечание на усмотрение.
- **`BookService.java:218-233`** — `similarity` для кандидатов из запасного поиска по автору считается по терминам названия (`terms`), которые у автор-кандидатов не совпадают, поэтому оценка фактически теряет смысл (почти всегда 0) и сортировка вырождается до алфавитного порядка названий. Рекомендация: для fallback-ветки считать схожесть по `authorTerms` (например, совпадение авторов/серий) или явно пометить, что fallback игнорирует схожесть.
- **`UploadHtmlController.java:33-35`** — `formats.add("ZIP")` вручную; хардкода `accept=".fb2,.pdf,.zip"` в `upload.html:36` и `upload.js:126` не синхронированы с `renderFactory.types()`. Если в будущем появится новый рендер (например EPUB), бейджи будут показаны, но `accept` проигнорирует его. Рекомендация — генерировать `accept` из `formats` или явно вынести ZIP отдельно.

### Методы больших размеров
- **`BookService.findSimilar` (L149-186)** — ~38 строк с несколькими вспомогательными методами (`normalize`, `terms`, `similarity`, `candidates`). Возможно выделить секцию формирования параметров (`normalized` + `terms`) в отдельный метод.
- **`BookWebUploadService.upload` (L80-135)** — ~55 строк; возможно выделить секцию «сохранить файл и посчитать метаданные» в отдельный метод.

### Разделиемое состояние
- **`BookWebUploadService.java:54`** — `pending` Map `ConcurrentHashMap` — потокобезопасен; `createdAt` и файлы — по `Clock`. Длительность очистки — `TEMP_MAX_AGE`, явно ограничен 24 часами.
- **`BookUploadService.java:42-43`** — `scanning` AtomicBoolean + `processLock` — поведение ожидаемое, не изменено.
- Никаких блоков для `pending` — нет потенциальных дедлоков; `upload` и `commit` могут конкурировать за одного и того же `id` (край на один юзер).

### @Transactional
- **Не найдено** `@Transactional` в новых файлах. `BookService#save` остаётся `@Transactional` (без изменений), `bookUploadService` — без `@Transactional` в `commit` пути файл-операции + сохранение книг не атомарны. Замечание — для ручной проверки, что commit не может завершиться частично, если `processAndGet` падает после успешной записи (см. `BookWebUploadService.java:143-171`).

### Критичные случаи
- **`BookWebUploadService.commit` (L143-171)** — при ошибке `processAndGet`: `target` удаляется, но `upload.file()` и `pending.remove(id)` не выполняются — клиент получает ошибку, а временный файл остаётся; при cancel клиент все равно сможет удалить файл. Это утечка — ожидается удаление `upload.file()` и `pending.remove(id)` в ветке failure.
- **`DirectoryParameters.java:19-21`** — 3-аргументный конструктор скрывает `temp` через `config.resolve("temp")`. Не используется в продакшен-коде, только в тестах. Hidden temp fallback — стоит прописать в документации записи или убрать.
- **`BookRepositorySearchImpl.searchAny` (L55-71)** — `LIKE` строка — `"%" + term + "%"`. Терм после `normalize` только буквы+цифры+пробел, поэтому `%` и `_` не теряются. Не требуется `escape`, но если внешние `terms` (по не-normalized) поступают из других источников — потребуется экранирование.
- **`BookUploadService.processArchive` (L137-150)** — `fs == null` проверяется внутри try. `try-with-resources` с `fs == null` не вызывает close; `fs.getPath("/")` — чтение архива; ошибки внутри walk ловятся и логируются.
- **`BookUploadService.processAndGet` (L169-180)** — `process()` никогда не выкидывает (он ловит исключение в `processFile`), поэтому если книга не регистрировалась — бросается `IOException` с неинформативным именем. Возможно, сообщение стоит упростить.

### Тесты
- **`BookWebUploadServiceTest.java`** (L1-282), **`BookServiceTest.java`** и **`BookRepositorySearchTest.java`** — новых тестов есть, ожидаемого формата по существующим тестах нет `@DisplayName` (по существующей конвенции проекта — нет), и нет `// act` / `// assert` (тоже по существующей конвенции). Тесты `findSimilarFallsBackToAuthor` и `findSimilarRanksExactTitleFirst` — достаточно полна. Рекомендация: добавить `@DisplayName` российской формулировки и расставить // act / // assert — чтобы соответствовать конвенции в ревью.
- **`BookRepositorySearchTest.searchAnyAuthorMatchesAnyTermIgnoringCase` (L155-167)** — тест лишь проверяет, что книга обходит Efremov; хорошее покрытие.

### Запуск
- Тесты: 8/8 BookWebUploadServiceTest, 9/9 BookServiceTest, 8/8 BookRepositorySearchTest — pass
- Checkstyle: pass (без предупреждений)
- Сборка: pass

## Рекомендации перед коммитом
1. Переименование `UploadCommitRequest` → `ApiUploadCommitRequest`
2. Defensive copy в `ApiUploadPreview.getSimilar` / `ApiUploadResult.getBooks`
3. `BookWebUploadService.commit` — на failure удалять temp файл и pending entry
4. Вынести ZIP/`accept` синхронизованное с `formats`
5. (опционально) Добавить `application.upload.cleanup-interval` в `application.yml`
6. `BookWebUploadService.java:212` — cleanup по mtime не подтверждает наличие `pending` — проверять файлы отдельно
