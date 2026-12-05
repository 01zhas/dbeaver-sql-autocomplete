# SQL Ghost Text 2.0.0 — Final Development & TDD Release Specification

## 1. Контекст проекта

Repository:
https://github.com/01zhas/dbeaver-sql-autocomplete

Existing Pull Request:
https://github.com/01zhas/dbeaver-sql-autocomplete/pull/1

Working branch: qa/release-2.0

Target release: 2.0.0

Current released preview: v2.0.0.preview

Runtime: Java 21, DBeaver, Eclipse SWT, OSGi.

Продолжай разработку в существующей ветке PR #1. Не создавай новую тестовую инфраструктуру с нуля.

Перед началом работы получи актуальное состояние ветки и прочитай:

- qa/BASELINE.md
- qa/README.md
- qa/release-manifest.json
- qa/requirements-traceability.json
- qa/release-gate.py
- docs/history/ROADMAP-2.0.0.md
- docs/history/USERFLOW-TEST-PLAN.md
- docs/history/PREDICTION-2.0.md
- DESIGN.md
- RELEASE-NOTES.md

Данный промпт является дополнением и уточнением существующей спецификации. Он заменяет предыдущие требования в части автоматизации, принятия подсказок и знаний о СУБД. Остальные требования сохраняются.

## 2. Текущее состояние

На момент постановки задачи:

```text
Release status: NOT READY

Requirements:
    Confirmed: 6
    Blocked: 67
    Total: 73

JUnit/jqwik: 44 checks passed
Release Gate tests: 16 passed
Critical mutations detected: 16/18

JMH samples: 1792
P95: 9.765 ms
P99: 14.461 ms

Quality improvement over 1.6.3:
    NOT CONFIRMED
```

Подтверждены JDBC-сценарии SQLite, PostgreSQL, MySQL и StarRocks.

На macOS и Linux проверены установка, удаление и повторная установка одного и того же ZIP.

Исправлены:

- восстановление истории при оборванном UTF-8;
- несовместимость SQLSyntaxManager с DBeaver CE 26.2.4.

Открытые блокеры:

- отсутствующий каталог 160 контрактов;
- миграция с 1.1.0;
- реальная SWT-приёмка;
- Windows 11;
- закрытый holdout;
- retained heap;
- две необнаруженные критические мутации;
- восьмичасовой soak test;
- пользовательская приёмка с пятью участниками;
- подтверждённое улучшение качества относительно 1.6.3.

Не считай перечисленные предыдущие результаты доказательством готовности нового commit.

## 3. Целевое поведение продукта

SQL Ghost Text должен предлагать не только правильные, но и полезные продолжения.

Четыре основных источника знаний:

```text
User Intelligence
    Персональная история
    Алиасы
    Повторяющиеся конструкции
    Предпочтения пользователя

Database Intelligence
    Таблицы
    Колонки
    Типы
    Связи
    Foreign Keys

Language Intelligence
    SQL-грамматика
    Scope
    AST
    SQL-диалект
    Контекст курсора

Database Capability Intelligence
    Встроенные функции
    UDF
    Операторы
    Типы данных
    Сигнатуры
    Диалектные SQL-конструкции
```

Основные критерии успеха:

1. Не галлюцинировать идентификаторы.
2. Активно переиспользовать изученные пользовательские конструкции.
3. Предлагать функции СУБД без предварительного обучения.
4. Предсказывать несколько токенов и SQL-фрагментов.
5. Не блокировать редактор.
6. Не допускать неконтролируемого роста памяти.
7. Подтверждать готовность релиза через независимый Release Gate.

Не используй LLM, embeddings, внешние API во время предсказания и векторные базы данных.

## 4. TDD и порядок работы

Используй Acceptance Test-Driven Development и RED → GREEN → REFACTOR.

```mermaid
flowchart TD
    A[Update acceptance specification] --> B[Freeze test contracts]
    B --> C[Run against current preview]
    C --> D[Identify real failures]
    D --> E[RED]
    E --> F[GREEN]
    F --> G[REFACTOR]
    G --> H[Full regression]
    H --> I[Randomized independent tests]
    I --> J[Performance and memory]
    J --> K[Real DBeaver integration]
    K --> L[Release Gate]
    L -->|NOT READY| D
    L -->|READY| M[Release candidate accepted]
```

Сначала зафиксируй новые требования и тесты отдельным коммитом.

Не исправляй production-код до воспроизведения соответствующей проблемы тестом.

Не ослабляй существующие тесты, кроме явно согласованных изменений пользовательского поведения, описанных в данной спецификации.

Переиспользуй JUnit, jqwik, JMH, JFR, Testcontainers, PIT и существующую инфраструктуру qa/.

## 5. Восстановление автоматизации

### 5.1. Пользовательская регрессия

После нескольких успешных выполнений:

```sql
SELECT * FROM Album al
WHERE al.Title = 'Big Ones'
```

Движок предлагает только:

```sql
SELECT * FROM Album
```

При этом не предлагает изученный алиас al и дальнейшую конструкцию WHERE.

Точность улучшилась, но автоматизация ухудшилась.

Это блокирующая функциональная регрессия.

### 5.2. Известные причины в preview

Проверь актуальность следующих наблюдений на текущей ветке:

- GhostTextAddIn вызывает автоматическое prediction раньше AliasSuggestions.
- PredictionEngine не разделяет объявление алиаса и ссылку на алиас.
- Historical replay ограничен кандидатами статистического ranker.
- При переходе между TABLE, ALIAS и COLUMN меняется metadata target, что обрывает продолжение.
- Confidence Gate чрезмерно ограничивает длину статистического продолжения.
- Небольшой quality corpus не выявляет ухудшение автоматизации.

Не ограничивайся снижением confidence thresholds.

### 5.3. Уровни доказательности

```text
L0 — Deterministic grammar and verified capabilities

L1 — Verified exact history and learned aliases

L2 — Normalized historical templates

L3 — Statistical prediction of unfamiliar SQL
```

Семантические ограничения обязательны для всех уровней.

Статистическая уверенность не должна использоваться как замена семантической валидности.

### 5.4. Главный алгоритм

```python
def predict(request):

    ctx = resolve_context(request)

    if not ctx.is_valid:
        return EMPTY

    providers = [
        deterministic_grammar,
        verified_exact_history,
        learned_aliases,
        verified_database_capabilities,
        normalized_templates,
        statistical_prediction
    ]

    for provider in providers:

        candidates = provider.generate(ctx)

        candidates = semantic_filter(
            ctx, candidates
        )

        candidates = append_only_filter(
            ctx, candidates
        )

        result = select_candidate(
            candidates,
            confidence_policy(provider)
        )

        if result is EMPTY:
            continue

        result = validate_insertion(ctx, result)

        if result is not EMPTY:
            return result

    return EMPTY
```

Не применяй детерминированное правило вне его SQL-контекста.

Если более приоритетный источник не дал валидного результата, продолжай проверку остальных источников.

## 6. Learned Aliases

Раздели:

```text
ALIAS_DECLARATION
ALIAS_REFERENCE
```

ALIAS_DECLARATION объявляет новый алиас.

ALIAS_REFERENCE ссылается на существующий видимый алиас.

Используй существующий AliasSuggestions как основу.

Ключ статистики:

```text
connectionId
catalog
schema
relationObjectId
alias
```

Сохраняй:

```text
executionCount
acceptanceCount
lastUsedAt
decayedFrequency
```

Формула:

```text
P(alias | relation) =
    (N_weighted(alias) + P_prior(alias))
    /
    (N_weighted(relation) + 1)
```

Если алиас использовался минимум в двух отдельных успешных исполнениях и является однозначным предпочтением пользователя, он должен предлагаться автоматически.

При нескольких предпочтительных алиасах ранжируй по взвешенной частоте, актуальности и совместимости с текущим scope.

Не предлагай занятый или зарезервированный алиас.

Поддерживай алиасы после FROM, JOIN, UPDATE и AS там, где это разрешено диалектом.

Обучение должно работать без перезапуска DBeaver.

## 7. Historical Fragment Replay

Точное историческое продолжение не должно зависеть от прохождения статистического Confidence Gate каждым токеном.

```python
def replay_history(ctx):

    matches = history.full_prefix_matches(ctx)

    for match in sort_by_recency(matches):

        state = ctx
        result = []

        for fragment in match.remaining_fragments:

            if fragment.contains_historical_literal:
                break

            if not validate_fragment(state, fragment):
                break

            if exceeds_budget(result, fragment):
                break

            next_state = simulate_append(
                state, fragment
            )

            if next_state is INVALID:
                break

            result.append(fragment)

            state = next_state

        if result:
            return join_fragments(result)

    return EMPTY
```

Поддерживай атомарные SQL-фрагменты:

```text
TABLE_IDENTIFIER
ALIAS_DECLARATION
ALIAS_REFERENCE
QUALIFIED_COLUMN
CLAUSE_KEYWORD
COMPARISON_OPERATOR
JOIN_PREDICATE
FUNCTION_CALL
OPERATOR_EXPRESSION
```

Исторические алиасы восстанавливай через bindings текущего scope.

Исторические литералы не вставляй автоматически.

Не восстанавливай неизвестные JSONPath, пароли, значения фильтров и пользовательские данные.

### Ожидаемое поведение

После обучения:

```text
Input:
SELECT * FROM Album |

Ghost:
al
```

```text
Input:
SELECT * FROM Album al|

Ghost:
 WHERE al.Title =
```

```text
Input:
SELECT * FROM Album al WHERE al.T|

Ghost:
itle =
```

Это минимальные ожидаемые продолжения при однозначной истории и доступных метаданных. Более длинная семантически корректная подсказка допускается.

Не подгоняй production-код под конкретные Album, al, Title или Big Ones.

## 8. Metadata Resolution During Prediction

Контекст меняется при генерации последовательности:

```text
TABLE
→ ALIAS_DECLARATION
→ WHERE
→ ALIAS_REFERENCE
→ COLUMN
→ OPERATOR
```

Используй metadata snapshots, доступные по canonical object ID.

Не ограничивай генерацию метаданными исходной позиции курсора.

Если необходимая информация отсутствует:

1. Сохрани уже подтверждённый фрагмент.
2. Останови продолжение на безопасной границе.
3. Запроси недостающие метаданные асинхронно.
4. Пересчитай подсказку, если revision ещё актуальна.

Запрещены JDBC-запросы внутри prediction hot path.

## 9. Confidence Policy

L0:

- Не требует исторических наблюдений.
- Применяется для однозначной грамматики и подтверждённых возможностей СУБД.

L1:

- Два наблюдения для устойчивого персонального шаблона.
- Одно наблюдение допускается для короткого однозначного продолжения.
- Семантическая проверка каждого фрагмента обязательна.
- При конкурирующих продолжениях учитывай неоднозначность.

L2:

```text
MIN_FIRST_PROBABILITY = 0.60
MIN_NEXT_PROBABILITY = 0.70
MIN_MARGIN = 0.10
MIN_OBSERVATIONS = 2
```

L3:

```text
MIN_FIRST_PROBABILITY = 0.65
MIN_NEXT_PROBABILITY = 0.80
MIN_MARGIN = 0.15
MIN_OBSERVATIONS = 3
```

Для статистических последовательностей используй:

```text
SequenceConfidence =
    exp(sum(log(P(token))) / tokenCount)
```

Геометрическое среднее является оценкой средней уверенности на токен, а не вероятностью корректности всей последовательности.

Не используй произведение вероятностей как единственный критерий остановки.

Сохрани проверку неоднозначности и OTHER probability mass.

Лимиты:

```text
MAX_TOKENS = 12
MAX_CHARS = 120
TIME_BUDGET_MS = 20
```

Начальные пороги являются экспериментальными. Зафиксируй итоговую конфигурацию на validation corpus до запуска закрытого holdout.

## 10. Keyboard Acceptance

Новая обязательная семантика:

```text
Tab          → ACCEPT_ALL
Right Arrow  → ACCEPT_NEXT_TOKEN
Esc          → DISMISS
Ctrl+Right   → стандартное действие редактора
```

Это осознанное изменение предыдущих требований.

### Tab

Принимает всю отображаемую рекомендацию одной операцией редактирования.

### Right Arrow

Принимает следующий SQL-токен либо недостающую часть текущего токена.

```text
Document:
SELECT * FROM |

Ghost:
Album al WHERE
```

Первое нажатие Right Arrow:

```text
Document:
SELECT * FROM Album|

Ghost:
 al WHERE
```

Второе нажатие Right Arrow:

```text
Document:
SELECT * FROM Album al|

Ghost:
 WHERE
```

Нажатие Tab:

```text
Document:
SELECT * FROM Album al WHERE|
```

### Алгоритм

```python
def handle_key(event, editor, preview):

    if not editor.is_writable:
        return PASS_TO_DBEAVER

    if popup_has_focus():
        return PASS_TO_POPUP

    if event.has_modifiers():
        return PASS_TO_DBEAVER

    if preview is EMPTY:
        return PASS_TO_DBEAVER

    if not preview.matches_revision(editor):
        dismiss_preview()
        return PASS_TO_DBEAVER

    if event.key == TAB:

        insert_atomically(
            preview.remaining_text
        )

        dismiss_preview()

        return CONSUMED

    if event.key == RIGHT_ARROW:

        fragment = next_sql_token_fragment(
            editor.left_text,
            preview.remaining_text,
            editor.dialect
        )

        if fragment is EMPTY:
            return PASS_TO_DBEAVER

        insert_atomically(fragment)

        preserve_remaining_preview_if_valid()

        schedule_prediction_refresh()

        return CONSUMED

    if event.key == ESC:

        dismiss_preview()

        return CONSUMED

    return PASS_TO_DBEAVER
```

Используй SQL Lexer, а не split по пробелам.

```text
Album               → один токен
get_json_string     → один токен
customer_id         → один токен
"Customer Name"     → один токен
`Order Details`     → один токен
>=                  → один токен
GROUP BY            → два токена
```

При частично введённом идентификаторе:

```text
Input: get_json_s|
Ghost: tring(

Right Arrow → tring
Tab         → tring(
```

Пробельные символы перед токеном принимаются вместе с ним.

Оставшиеся пробелы без последующего токена могут быть приняты одной последней операцией.

Не разбивай surrogate pairs, quoted identifiers и многосимвольные операторы.

Не перехватывай штатные действия, когда подсказки нет.

Не нарушай Shift+Right, выделение текста, режим read-only и навигацию popup.

Каждое принятие должно поддерживать отдельную операцию Undo.

Tab не должен вставлять скрытый текст.

Если шаблон предусматривает специальную позицию курсора, например LIKE '%%', применяй cursorBack только после полного принятия шаблона.

Обнови соответствующие UF-06, UF-07, UF-23, документацию, Preferences и старые тесты клавиш. Зафиксируй причину изменения требований.

## 11. Database Knowledge Engine

Создай локальный версионированный каталог возможностей конкретной СУБД.

Движок должен знать функции, которые пользователь ещё никогда не использовал.

Например:

```sql
SELECT get_json_s
```

В StarRocks при однозначном совпадении проверенной функции ожидается:

```text
tring(
```

История использования может быть пустой.

### Архитектура

```mermaid
flowchart TD
    A[DBeaver SQLDialect] --> E[Capability Registry]
    B[JDBC Metadata] --> E
    C[Native Database Catalog] --> E
    D[Versioned Knowledge Packs] --> E

    E --> F[Function Index]
    E --> G[Syntax Index]
    E --> H[Type Registry]

    F --> I[Candidate Providers]
    G --> I
    H --> I

    J[Personal History] --> K[Contextual Ranker]
    I --> K

    K --> L[Semantic Validation]
    L --> M[Ghost Text or Popup]
```

Не создавай универсальный SQL language server.

Переиспользуй существующие SQLDialect, PatriciaTrie, IdentifierIndex и CompletionCache.

## 12. Источники знаний СУБД

### 12.1. DBeaver

Используй доступные API:

```java
getFunctions()
getMatchedKeywords()
getCompletionStatementKeywords()
```

Также используй данные о quoting, типах, операторах и семантическом SQL-контексте.

Проверяй совместимость с CE 26.2.4 и 26.2.5.

### 12.2. JDBC

Используй поддерживаемые драйвером методы DatabaseMetaData:

```java
getFunctions()
getFunctionColumns()
getProcedures()
getProcedureColumns()
getTypeInfo()
getSQLKeywords()
getStringFunctions()
getNumericFunctions()
getTimeDateFunctions()
getSystemFunctions()
```

Не считай JDBC-каталог полным.

### 12.3. Native Database Catalog

StarRocks:

```sql
SHOW FULL BUILTIN FUNCTIONS;
```

Проверяй поддержку команды активной версией сервера.

PostgreSQL:

```sql
SELECT
    n.nspname,
    p.proname,
    pg_get_function_identity_arguments(p.oid),
    pg_get_function_result(p.oid),
    p.prokind
FROM pg_catalog.pg_proc p
JOIN pg_catalog.pg_namespace n
    ON n.oid = p.pronamespace;
```

Учитывай search_path, schema visibility, права доступа и перегрузки.

MySQL:

- INFORMATION_SCHEMA.ROUTINES для хранимых routines.
- JDBC metadata.
- Версионированный каталог встроенных функций.

SQLite:

- PRAGMA function_list при поддержке серверной или встроенной версией.
- Официальный каталог функций.

Все запросы асинхронны, ограничены timeout и закрывают ресурсы.

Не выполняй функции для проверки их существования.

### 12.4. Knowledge Packs

Используй официальные источники:

```text
StarRocks:
https://github.com/StarRocks/starrocks
https://docs.starrocks.io/docs/sql-reference/

PostgreSQL:
https://github.com/postgres/postgres
https://www.postgresql.org/docs/

MySQL:
https://dev.mysql.com/doc/

SQLite:
https://www.sqlite.org/lang_corefunc.html
https://www.sqlite.org/lang_aggfunc.html
```

Для StarRocks проверь возможность извлечения каталога из:

```text
gensrc/script/starrocks_builtins_functions.py
```

Генерируй локальные Knowledge Packs при сборке или отдельной командой обновления.

Фиксируй:

```text
databaseProduct
sourceVersion
sourceCommit
sourceUrl
license
checksum
generatedAt
```

Проверяй лицензию и право распространения извлечённых данных.

Не копируй целиком официальную документацию.

Не скачивай документацию при каждом открытии редактора.

## 13. Capability Registry

```text
DatabaseIdentity:
    connectionId
    databaseProduct
    databaseVersion
    dialectId
    driverId
    catalog
    schema
```

Не определяй СУБД только по JDBC-протоколу.

StarRocks, Doris, MySQL и MariaDB могут использовать совместимые протоколы, но имеют разные функции и синтаксис.

Структура:

```text
FunctionDescriptor:
    canonicalId
    databaseProduct
    supportedVersions
    catalog
    schema
    name
    aliases
    functionKind
    category
    argumentTypes
    optionalArguments
    variadic
    returnType
    syntaxTemplate
    allowedContexts
    source
    verificationStatus
    documentationUrl
```

Типы возможностей:

```text
SCALAR_FUNCTION
AGGREGATE_FUNCTION
WINDOW_FUNCTION
TABLE_FUNCTION
PROCEDURE
OPERATOR
DATA_TYPE
CAST_EXPRESSION
SYNTAX_TEMPLATE
```

Статусы:

```text
VERIFIED
SUPPORTED_BY_DIALECT
HISTORICAL_ONLY
UNKNOWN
UNSUPPORTED
```

Источники по приоритету подтверждения:

1. Native server catalog.
2. Version-matched official knowledge pack.
3. DBeaver dialect metadata.
4. JDBC metadata.
5. User history.

При конфликте учитывай полноту источника, версию сервера и достоверность данных.

Отсутствие функции в неполном каталоге не означает UNSUPPORTED.

Храни перегрузки отдельно.

Статические Knowledge Packs могут совместно использоваться подключениями к одинаковым подтверждённым версиям СУБД.

Динамические UDF и история изолируются по подключению.

## 14. Function Candidate Generation and Ranking

```python
def function_candidates(ctx):

    functions = registry.prefix_search(
        ctx.database_identity,
        ctx.partial_token
    )

    functions = filter_supported_versions(
        functions
    )

    functions = filter_allowed_contexts(
        functions, ctx
    )

    functions = filter_scope(
        functions, ctx
    )

    return rank_functions(functions, ctx)
```

Совместимость типов:

```text
COMPATIBLE
INCOMPATIBLE
UNKNOWN
```

При UNKNOWN не подставляй аргумент как гарантированно подходящий.

Формула ранжирования:

```text
FunctionScore =
    0.35 × PrefixMatch
  + 0.25 × ContextFit
  + 0.20 × TypeCompatibility
  + 0.15 × PersonalFrequency
  + 0.05 × Recency
```

Признаки нормализуются в диапазон 0–1.

Недоступные признаки исключаются, веса перенормализуются.

Это эвристический score, а не эмпирическая вероятность принятия.

Для однозначной подтверждённой функции не требуй исторических наблюдений.

При неоднозначности показывай допустимые варианты в popup.

## 15. Function Signature Assistance

Отслеживай:

```text
Current function
Current argument index
Available overloads
Expected argument types
Visible compatible columns
Return type
Nested function depth
```

Не определяй номер аргумента простым подсчётом запятых.

Учитывай вложенные функции, скобки, строки, массивы и диалектные конструкции.

Пример:

```sql
SELECT get_json_string(
    |
FROM events e
```

При доступной подходящей колонке e.payload движок может предложить её как аргумент.

Совместимость VARCHAR не доказывает, что колонка содержит JSON.

Не выдумывай JSONPath.

Не вставляй placeholder из документации как реальный идентификатор.

Не дублируй существующие скобки.

В SuggestionPicker показывай:

- имя функции;
- сигнатуру;
- категорию;
- тип результата;
- доступные перегрузки;
- краткое описание при наличии;
- официальный источник.

## 16. Dialect-specific Syntax Templates

Поддерживай подтверждённые конструкции:

```text
CAST
CASE WHEN
BETWEEN
IS NULL
EXISTS
WITH
OVER
PARTITION BY
GROUPING SETS
JSON operators
Array operators
Date interval expressions
Dialect-specific SHOW commands
```

Не предполагай одинаковую поддержку во всех СУБД.

Структура шаблона:

```text
templateId
dialect
supportedVersions
allowedContexts
requiredTokens
optionalTokens
argumentConstraints
insertionText
cursorPlacement
```

Заполняй только подтверждённые части.

Не выдумывай аргументы, имена таблиц, колонки и значения.

## 17. Learning Pipeline

Проверь полный production pipeline:

```text
Successful query execution
→ HistoryCapture
→ FeedbackCollector
→ HistoryIndex
→ Published snapshot
→ Candidate providers
→ Ranking
→ Ghost Text
```

Отдельные успешные исполнения увеличивают статистику.

Одно событие не учитывается дважды.

Принятие подсказки и последующее исполнение одного запроса не должны неконтролируемо дублировать наблюдение.

Обновления доступны после обработки очереди обучения, без ожидания записи файла и без перезапуска.

При изменении запроса отзывай неподтверждённые наблюдения согласно существующей спецификации.

При отключённом обучении история не пополняется.

Очистка истории удаляет learned aliases, шаблоны и статистику выбранного подключения.

## 18. Authoritative Contract Catalog — 160

Данный раздел является отсутствующим исходным каталогом SOURCE-160.

Сохрани его отдельным версионируемым файлом:

```text
qa/contracts-160.md
```

Каждый контракт должен иметь стабильный ID, предусловия, проверяемое свойство, тип теста и связь с requirements-traceability.json.

Наличие документа само по себе не подтверждает реализацию 160 проверок.

### A. SQL Grammar

```text
001. Дополнение частично введённого ключевого слова.
002. Отсутствие автоподсказки на пустой строке.
003. Корректное продолжение после SELECT.
004. Корректное продолжение после SELECT *.
005. Таблицы после FROM.
006. Таблицы после JOIN.
007. Допустимые кандидаты в WHERE.
008. Допустимые кандидаты в GROUP BY.
009. Допустимые кандидаты в ORDER BY.
010. Корректное поведение в HAVING.
011. Функции активного диалекта.
012. Оконные функции.
013. Незавершённые SQL-выражения.
014. Quoted identifiers.
015. Исключение неподдерживаемых конструкций.
```

### B. Scope Resolution

```text
016. Единственный видимый алиас.
017. Несколько видимых алиасов.
018. Колонки принадлежат правильному источнику.
019. Неизвестный алиас не разрешается.
020. Изоляция алиасов соседних statements.
021. Изоляция соседних подзапросов.
022. Shadowing алиасов.
023. Коррелированные подзапросы.
024. Область видимости CTE.
025. Колонки проекции CTE.
026. Колонки derived table.
027. Независимые bindings при Self JOIN.
028. Одноимённые колонки разных таблиц.
029. Переименование алиаса.
030. Удаление источника из запроса.
```

### C. Statement Boundaries

```text
031. Разделение по точке с запятой.
032. Точка с запятой внутри строки.
033. Точка с запятой внутри комментария.
034. Многострочный statement.
035. Соседние независимые SELECT без разделителя.
036. UNION ALL.
037. INTERSECT и EXCEPT.
038. WITH и основной SELECT.
039. Вложенные SELECT.
040. Изоляция scope при обрезанном контексте.
```

### D. History and Personalization

```text
041. Изоляция истории подключений.
042. Изоляция одноимённых объектов разных схем.
043. Полное историческое совпадение.
044. Приоритет актуальной точной истории.
045. Отсутствие переноса чужих алиасов.
046. Восстановление алиасов шаблонов.
047. Отсутствие утечки исторических литералов.
048. Влияние подтверждённых наблюдений.
049. Отсутствие обучения на непринятых подсказках.
050. Полная очистка истории подключения.
```

### E. Ranking

```text
051. Исключение недопустимых кандидатов.
052. Совместимость с введённым префиксом.
053. Единственный подтверждённый вариант.
054. Отказ от необоснованной подсказки.
055. Детерминированность одинакового состояния.
056. Независимость от порядка кандидатов.
057. Устойчивость к нерелевантным объектам.
058. Влияние релевантной истории.
059. Отсутствие ложной уникальности после Top-K.
060. Отсутствие выдуманных идентификаторов.
```

### F. Metadata and Cache

```text
061. Пустой кеш.
062. Медленная загрузка метаданных.
063. Недоступное подключение.
064. Изоляция кешей подключений.
065. Изоляция кешей схем.
066. Обновление после CREATE TABLE.
067. Инвалидация после DROP TABLE.
068. Обновление после ALTER TABLE.
069. Отбрасывание устаревшего ответа.
070. Восстановление после ошибки загрузки.
```

### G. JOIN

```text
071. Подтверждённый Foreign Key.
072. Корректные алиасы в JOIN.
073. Обратное направление FK.
074. Составной Foreign Key.
075. Self JOIN.
076. Несовместимые типы колонок.
077. Одноимённые колонки не считаются FK.
078. Корректная правая часть равенства.
079. Отсутствие дублирования условия JOIN.
080. Неоднозначные связи требуют уточнения.
```

### H. Ghost Text UX

```text
081. Отображается только недостающий суффикс.
082. Текст слева не изменяется.
083. Текст справа не дублируется.
084. Обновление при вводе символа.
085. Обновление после Backspace.
086. Tab принимает всю рекомендацию.
087. Right Arrow принимает следующий токен.
088. Ctrl+Right сохраняет штатное действие.
089. Esc скрывает подсказку.
090. После известного алиаса и точки открывается список.
```

Контракты 087 и 088 обновлены согласно новой согласованной семантике клавиш.

### I. Concurrency

```text
091. Отбрасывание устаревшей revision.
092. Смена подключения во время расчёта.
093. Закрытие редактора во время расчёта.
094. Изоляция параллельных редакторов.
095. Одновременное обучение и предсказание.
```

### J. Robustness

```text
096. Случайный повреждённый SQL.
097. Незакрытые строки, комментарии и скобки.
098. Большие каталоги метаданных.
099. Длинные запросы и высокая частота ввода.
100. Ограниченность кешей и фоновых задач.
```

### K. Case, Unicode and Encoding

```text
101. SQL полностью в lowercase.
102. SQL полностью в UPPERCASE.
103. Смешанный регистр SQL keywords.
104. Смешанный регистр keywords и identifiers.
105. Сохранение стиля регистра.
106. Диалектный case folding identifiers.
107. Case-sensitive quoted identifiers.
108. Объекты, отличающиеся только регистром.
109. Идентификаторы на кириллице.
110. Китайские и другие Unicode-идентификаторы.
111. Unicode supplementary characters и UTF-16 offsets.
112. Идентификаторы с пробелами и спецсимволами.
113. Экранированные кавычки в идентификаторах.
114. Незакрытые двойные кавычки и backticks.
115. Независимость нормализации от системной locale.
```

### L. Long SQL and Complex Syntax

```text
116. Граница размера исторического фрагмента.
117. Граница окна анализа.
118. SQL длиной 100000–1000000 символов.
119. Тысячи независимых statements.
120. Сотни JOIN.
121. Сотни или тысячи колонок SELECT.
122. Большие списки IN.
123. Вложенные CASE WHEN.
124. Глубокие цепочки функций.
125. Несколько взаимосвязанных CTE.
126. Recursive CTE.
127. Глубоко вложенные коррелированные подзапросы.
128. UNION и другие set operations.
129. Длинные JSON, dollar quotes и комментарии.
130. Диалектные CAST, JSON, FILTER, QUALIFY.
```

### M. Memory, Resources and Lifecycle

```text
131. Память после запуска без истории.
132. Память после загрузки большой истории.
133. Ограниченность Token Trie.
134. Ограниченность N-gram Index.
135. Ограниченность Schema Graph.
136. Ограниченность кеша метаданных.
137. Ограниченность фоновой очереди.
138. Освобождение закрытых редакторов.
139. Освобождение ресурсов закрытых подключений.
140. Очистка всех связанных индексов истории.
141. Удаление вклада вытесненных наблюдений.
142. Ограниченность роста при повторных исполнениях.
143. Удаление listeners закрытого подключения.
144. Корректное восстановление после перезапуска.
145. Отсутствие устойчивого роста retained heap.
```

### N. Real-world Editing and Recovery

```text
146. Вставка большого SQL через Clipboard.
147. Вставка SQL с CRLF и LF.
148. Табуляции, пробелы и пустые строки.
149. Перемещение курсора между участками документа.
150. Редактирование в середине SQL.
151. Undo после принятия Ghost Text.
152. Redo после Undo.
153. Выделение и замена текста.
154. Быстрый ввод с последовательным Backspace.
155. Одновременное редактирование нескольких файлов.
156. Переподключение после сетевого сбоя.
157. Смена активной схемы.
158. Повреждённый или частично записанный файл истории.
159. Миграция истории после обновления.
160. Выгрузка, отключение и повторная активация плагина.
```

## 19. Additional Acceptance Contracts — 60

Создай дополнительный каталог:

```text
qa/contracts-automation-database-knowledge.md
```

### Automation

```text
AUTO-001. Выученный алиас после двух исполнений.
AUTO-002. Алиас доступен без открытия popup.
AUTO-003. Алиас сохраняется после перезапуска.
AUTO-004. Изоляция алиасов подключений.
AUTO-005. Конфликт занятых алиасов.
AUTO-006. Воспроизведение изученного WHERE.
AUTO-007. TABLE → ALIAS → WHERE → COLUMN.
AUTO-008. Смена metadata target.
AUTO-009. История с разным регистром.
AUTO-010. Влияние повторных исполнений.
AUTO-011. Нормализация алиасов.
AUTO-012. Защита исторических литералов.
AUTO-013. Исключение удалённой таблицы.
AUTO-014. Безопасный префикс при неполном кеше.
AUTO-015. Длинное историческое продолжение.
AUTO-016. Обязательная однозначная подсказка.
AUTO-017. Обучение без перезапуска.
AUTO-018. Реальный UI-сценарий с алиасом.
AUTO-019. Полная очистка персонализации.
AUTO-020. Рост Coverage без потери семантики.
```

### Keyboard

```text
KEY-001. Tab принимает всю видимую рекомендацию.
KEY-002. Right Arrow принимает один токен.
KEY-003. Частично введённое слово дополняется.
KEY-004. Последовательное принятие токенов.
KEY-005. Принятие SQL keyword.
KEY-006. Идентификатор с underscore.
KEY-007. Quoted identifier с пробелами.
KEY-008. Многосимвольный оператор.
KEY-009. Unicode и UTF-16.
KEY-010. Пробелы и переносы строк.
KEY-011. Штатные клавиши при отсутствии Ghost Text.
KEY-012. Устаревшая revision.
KEY-013. Undo после полного принятия.
KEY-014. Undo после частичного принятия.
KEY-015. Конфликт со штатным autocomplete DBeaver.
```

### Database Knowledge

```text
DBK-001. Функция без пользовательской истории.
DBK-002. StarRocks get_json_string.
DBK-003. Функция с несколькими перегрузками.
DBK-004. Функция без аргументов.
DBK-005. Функция с optional arguments.
DBK-006. Variadic function.
DBK-007. Aggregate function.
DBK-008. Window function.
DBK-009. Table function.
DBK-010. User-defined function.
DBK-011. Изоляция функций разных СУБД.
DBK-012. Различия StarRocks и MySQL.
DBK-013. Функция неподдерживаемой версии.
DBK-014. Неизвестная версия сервера.
DBK-015. Нижний и верхний регистр функций.
DBK-016. Совместимый тип аргумента.
DBK-017. Несовместимый тип аргумента.
DBK-018. Неизвестный тип аргумента.
DBK-019. Вложенные вызовы функций.
DBK-020. Запятая внутри строкового аргумента.
DBK-021. Отсутствие дублирования скобок.
DBK-022. Отсутствие выдуманных JSONPath.
DBK-023. Недоступность системного каталога.
DBK-024. Инвалидация после смены подключения.
DBK-025. Диалектные операторы, типы и шаблоны.
```

Итого: 220 поведенческих контрактов.

Существующие FR, UF, PE, PERF и UX requirements сохраняются.

Не создавай дублирующие тесты, если один сценарий независимо подтверждает несколько контрактов. Используй traceability matrix.

## 20. Независимая генерация тестов

Используй jqwik и существующие генераторы.

Тестовые SQL формируй из независимой структурной модели.

Oracle должен знать:

```text
Allowed object IDs
Forbidden object IDs
Visible sources
Visible aliases
Expected token types
Allowed insertion
Expected cursor position
Expected UI state
```

Не используй production parser и ranker как единственный источник ожидаемых результатов.

Генерируй:

```text
Connections: 1–10
Schemas: 1–100
Tables: 1–10000
Columns: 1–500 per table
History observations: 0–100000
SQL length: 1–1000000 characters
Nested scope depth: 0–32
Editor events: 1–10000
```

Большие значения используются в специальных stress profiles, а не в полном декартовом произведении параметров.

Проверяй границы:

```text
511, 512, 513
4095, 4096, 4097
8191, 8192, 8193
65535, 65536, 65537
100000
1000000
```

История:

```text
0, 1, 2, 3, 5, 10
499, 500, 501
4999, 5000, 5001
9999, 10000, 10001
100000
```

Автоматически проверяй актуальные конфигурационные лимиты в точках limit − 1, limit и limit + 1.

Metamorphic transformations:

```text
lowercase keywords
uppercase keywords
mixed case
alias renaming
object renaming
safe comments
whitespace
LF → CRLF
metadata reordering
unrelated statements
unrelated connection history
move statement into large document
```

Не требуй одинакового результата после преобразования, если оно законно меняет семантику или персональный приоритет.

Запускай Locale.ROOT, en_US и tr_TR.

Используй новые seed и сохраняй минимальный воспроизводимый пример каждого сбоя.

## 21. Дополнительные реальные сценарии

Проверяй:

- SQL с курсором внутри существующего текста.
- Алиас объявлен далеко за пределами окна анализа.
- Вставка SQL на тысячи строк.
- Медленная загрузка метаданных при продолжающемся вводе.
- Несколько редакторов и подключений.
- Быстрое принятие токенов стрелкой вправо.
- Tab после частичного принятия.
- IME и Unicode input.
- Закрытие редактора при активном prediction.
- Смена подключения при активном metadata request.
- ALTER TABLE между двумя запросами автокомплита.
- Перезапуск после частичной записи истории.
- Отсутствие прав чтения системного каталога функций.
- Изменение версии СУБД.
- Смена search_path.
- Одинаковые имена функций и колонок.
- Разные перегрузки функций с одинаковым именем.

Для сложного или невалидного SQL безопасный отказ допустим.

Для однозначного положительного сценария подсказка обязательна.

## 22. Quality Gate

Существующие десять replay cases не являются достаточным доказательством качества.

Расширь корпус минимум до 1000 независимых typing cases.

Разделение:

```text
70% training
15% validation
15% sealed holdout
```

Разделяй данные хронологически.

Связанные варианты одного исходного запроса не должны попадать в разные наборы случайным образом.

Исключи утечку будущих наблюдений.

Фиксируй версию исходного корпуса, baseline JAR и checksum.

Измеряй:

```text
Top-1 Accuracy
MRR
Precision
Coverage
Next Token Accuracy
Keystroke Savings
Invalid Suggestion Rate
Flicker Rate
Learned Alias Recall
Historical Replay Coverage
Template Recall
Cold-start Function Recall
Function Signature Accuracy
Next-token Acceptance Accuracy
Learning Visibility Latency
```

Отдельно измеряй:

```text
0 historical executions
1 historical execution
2 historical executions
3 historical executions
5 historical executions
10 historical executions
```

Для повторяющихся запросов измеряй learning curve.

### Формулы

```text
Precision =
    correct suggestions / offered suggestions

Coverage =
    offered suggestions / eligible typing positions

Useful Coverage =
    correct suggestions / eligible typing positions

Keystroke Savings =
    (manually required keys - actual required keys)
    / manually required keys
```

Отдельно учитывай:

- принятие через Tab;
- принятие через Right Arrow;
- исправления неправильных подсказок;
- фактическую длину принятого продолжения;
- отказ от предложения.

Не называй offline replay реальной долей пользовательских принятий.

### Обязательные условия

```text
Invalid suggestions on mandatory contracts = 0

Mandatory positive scenarios pass rate = 100%

Coverage per context >= pinned baseline floor

Precision at matched coverage >= 1.6.3

Keystroke Savings >= 1.6.3
```

Дополнительно на зафиксированном holdout должны улучшиться Useful Coverage и Keystroke Savings относительно preview.

На заранее выделенных персональных сценариях должны наблюдаться улучшения Learned Alias Recall и Historical Replay Coverage.

Не повышай Precision искусственным уменьшением Coverage.

Зафиксируй правила оценки значимости улучшений и минимальные значения по контекстам до финального holdout.

## 23. Performance Gate

Сохрани действующие требования:

```text
Prediction engine:
    P50 <= 10 ms
    P95 <= 30 ms
    P99 <= 50 ms

Real DBeaver:
    Keypress → Ghost Text P95 <= 100 ms
    Popup warm-cache P95 <= 200 ms
```

Стенд:

```text
CPU: >= 4 vCPU
RAM: >= 8 GiB
SQL document: >= 100 KB
Tables: >= 200
Columns per table: >= 30
Warmups: >= 20
Measured actions: >= 200
P99 measurements: >= 1000
JDBC artificial delay: >= 3000 ms
```

Измеряй cold и warm cache отдельно.

Headless JMH не заменяет измерение реального SWT.

Измеряй задержки отдельно:

```text
Context resolution
Candidate generation
Historical replay
Function registry lookup
Ranking
Ghost rendering
Acceptance
History update
```

При превышении вычислительного бюджета возвращай безопасный проверенный префикс.

Не допускай ложного улучшения производительности за счёт отсутствия полезных подсказок.

## 24. Memory Gate

В предыдущем диагностическом прогоне preview наблюдалось приблизительно 6.78 MiB allocations per operation.

Это не доказательство утечки памяти, но отдельный повод для профилирования.

Определи причины allocations:

- повторное создание IdentifierIndex;
- копирование метаданных;
- построение графов при предсказании;
- повторная токенизация длинного документа;
- создание временных коллекций;
- повторное построение SQL context;
- публикация snapshots.

Проверь перечисленные гипотезы через JFR, а не принимай их за установленные причины.

Не создавай полные копии каталога функций для каждого редактора.

### Профили

```text
SMALL
    1000 observations
    1000 objects
    1 editor

MEDIUM
    10000 observations
    10000 objects
    5 editors

LARGE
    100000 incoming observations
    100000 objects
    20 editors
```

Начальные диагностические retained heap budgets:

```text
SMALL: 32 MiB
MEDIUM: 128 MiB
LARGE: 256 MiB
```

Подтверди бюджеты независимым baseline до фиксации release policy.

Измеряй:

```text
Retained plugin heap
Peak heap
Allocated bytes per operation
Allocation rate
GC pause time
Active threads
Pending tasks
Cache size
History size
Graph size
Capability registry size
Retained closed editors
```

Используй heap dumps и retained object analysis для подтверждения утечек.

Не используй общий JVM heap как замену retained heap плагина.

Сохраняй одинаковую конфигурацию JVM между сравниваемыми прогонами.

### Soak

```text
CI: 30 minutes
Nightly: 120 minutes
Release candidate: 480 minutes
```

Не сокращай обязательный восьмичасовой тест ради закрытия релиза.

## 25. Mutation Testing

Сохрани существующие 18 критических мутаций.

Две необнаруженные мутации требуют реального редакторного oracle. Не отмечай их как обнаруженные headless-тестами.

Добавь мутации:

```text
Disable learned alias provider
Require history for verified database function
Ignore database product identity
Ignore function version constraints
Mix function catalogs between connections
Accept all on Right Arrow
Accept only one token on Tab
Split quoted identifier by whitespace
Ignore historical replay scope
Return EMPTY for all ambiguous contexts
Disable capability cache bounds
Ignore partial-token UTF-16 boundaries
```

Проверяй реальные наблюдаемые дефекты.

Все применимые неэквивалентные критические мутации должны обнаруживаться тестами.

Не увеличивай mutation score искусственными или тривиальными проверками исходного кода.

## 26. Закрытие существующих Release Blockers

### SOURCE-160

Импортируй каталог из раздела 18.

Свяжи все 160 контрактов с исполняемыми тестами или обязательными ручными сценариями.

Не закрывай SOURCE-160 только созданием Markdown-файла.

### Migration 1.1.0

Найди оригинальный архив в GitHub Releases, Git history, доступных CI artifacts или других подтверждённых источниках проекта.

Если оригинал отсутствует, проверь возможность воспроизводимой сборки из достоверного исходного commit.

Зафиксируй происхождение и checksum.

Не создавай фиктивную 1.1.0 из современной версии.

Если достоверного артефакта нет, оставь migration gate BLOCKED и сформируй точный запрос владельцу проекта.

### FR-04 и UF-13

В BASELINE.md зафиксировано противоречие между требованиями к отображению полного имени и алиаса в карточке колонки и текущей документацией.

Сохрани исходное требование до отдельного продуктового решения.

Предлагаемое разрешение: отображать полное имя и алиас компактно в карточке без избыточного визуального повторения.

Не считать это решение согласованным автоматически.

### SWT

Используй реальный DBeaver.

Проверь Ghost Text, popup, клавиши, focus owner, Undo/Redo, cursor placement, отмену и переключение контекста.

SWTBot либо другой совместимый UI automation tool допускается после проверки совместимости.

### Windows

Сохрани Windows 11 в обязательной матрице.

Проверь:

- чистую установку;
- миграцию;
- runtime bundle;
- горячие клавиши;
- старый p2-профиль;
- перезапуск;
- фактический вызов Ghost Text.

### Holdout

Используй отдельный corpus, недоступный агенту-разработчику.

Случайные seed в публичном репозитории не являются закрытым holdout.

### User Acceptance

Сохрани существующее требование пяти участников.

Не менее четырёх должны самостоятельно выполнить каждую обязательную задачу.

Не создавай фиктивных участников и результатов.

## 27. Compatibility Matrix

Сохрани обязательную матрицу:

```text
OS:
    Windows 11
    Linux
    macOS

Database:
    PostgreSQL
    MySQL
    SQLite
    StarRocks

DBeaver:
    CE 26.2.4

Java:
    21
```

Все 12 OS/database combinations должны получить предусмотренные доказательства.

Дополнительно сохрани регрессионную совместимость с CE 26.2.5.

Не используй API, доступные только в 26.2.5, без совместимого fallback.

Проверяй именно установленный кандидатный ZIP, а не только классы из test classpath.

Результаты предыдущего ZIP не переносятся автоматически на новый артефакт.

## 28. Diagnostics

Добавь обезличенные reason codes:

```text
NO_HISTORY
NO_CANDIDATE_PROVIDER
INVALID_SCOPE
METADATA_MISSING
METADATA_INCOMPLETE
FUNCTION_NOT_SUPPORTED
FUNCTION_VERSION_UNKNOWN
FUNCTION_SIGNATURE_UNKNOWN
INCOMPATIBLE_ARGUMENT_TYPE
AMBIGUOUS_OVERLOAD
LOW_SUPPORT
LOW_PROBABILITY
HIGH_ENTROPY
TIME_BUDGET_EXCEEDED
STALE_CONTEXT
KEYBOARD_CONFLICT
```

Диагностика должна объяснять отсутствие Ghost Text.

Собирай:

```text
provider
reasonCode
candidateCount
historySupport
confidence
elapsedTime
metadataState
```

Не записывай чувствительный SQL, литералы и метаданные корпоративных подключений в публичные логи.

Используй ограниченные диагностические буферы.

## 29. Обновление Release Gate

Не создавай второй Release Gate.

Расширь существующие:

```text
qa/release-manifest.json
qa/requirements-traceability.json
qa/release-gate.py
```

Добавь:

- каталог 160 контрактов;
- 60 дополнительных контрактов;
- learned alias requirements;
- historical replay requirements;
- keyboard requirements;
- database knowledge requirements;
- quality metrics;
- capability registry memory requirements.

Не удаляй существующие FR, UF, PE, PERF и UX requirements.

Обнови старые тесты клавиш только в соответствии с новым явно заданным поведением.

Обнови тесты самого Release Gate.

Обязательно проверь, что gate блокирует выпуск при:

```text
Missing contract
Unimplemented mandatory test
Skipped required test
Failed learned alias test
Failed keyboard test
Unsupported function suggestion
Quality regression
Incomplete platform matrix
Missing migration evidence
Missing retained heap evidence
Incomplete soak
Missing holdout
Missing user acceptance
Wrong artifact checksum
Wrong commit
Incorrect bundle version
```

Не допускай READY для preview bundle.

Для финальной проверки разрешается собрать кандидатный ZIP с версией 2.0.0, не публикуя и не тегируя его как стабильный релиз.

Публикация стабильного релиза разрешается только после успешного Release Gate и согласования владельцем.

## 30. Защита от подгонки

Development Agent:

- реализует production-код;
- исправляет дефекты;
- выполняет открытую регрессию.

QA Agent:

- поддерживает независимый oracle;
- проверяет acceptance contracts;
- генерирует новые сценарии;
- управляет закрытым holdout.

Запрещено:

- hardcode конкретных SQL-строк;
- специальное поведение для тестовых объектов;
- использование seed в production;
- ослабление assertions;
- удаление проблемных сценариев;
- обучение на holdout;
- изменение release thresholds после получения holdout-результатов;
- возвращение EMPTY ради успешной проверки Precision;
- фиктивные отчёты PASS;
- подмена реального UI headless mock.

Проверяй новые seed после каждого исправления.

Сохраняй минимальные воспроизводимые regression cases.

## 31. Порядок реализации

PHASE 1 — Acceptance specification

1. Обновить существующую ветку PR #1.
2. Импортировать 160 контрактов.
3. Добавить 60 новых контрактов.
4. Обновить traceability matrix.
5. Обновить Release Gate.
6. Зафиксировать тестовые контракты отдельным коммитом.
7. Выполнить baseline.

PHASE 2 — Automation

8. Воспроизвести пользовательский сценарий с Album.
9. Исправить learned alias provider.
10. Проверить learning pipeline.
11. Исправить historical fragment replay.
12. Исправить переходы metadata target.
13. Внедрить confidence policies L0–L3.
14. Выполнить randomized regression.

PHASE 3 — Keyboard

15. Реализовать Tab ACCEPT_ALL.
16. Реализовать Right Arrow ACCEPT_NEXT_TOKEN.
17. Проверить реальные SWT key events.
18. Проверить Undo/Redo и конфликты DBeaver.

PHASE 4 — Database Intelligence

19. Интегрировать DBeaver SQLDialect.
20. Интегрировать JDBC metadata.
21. Добавить native catalog adapters.
22. Добавить Knowledge Packs.
23. Реализовать Capability Registry.
24. Реализовать function ranking.
25. Реализовать signature assistance.
26. Реализовать dialect-specific syntax templates.

PHASE 5 — Quality and performance

27. Расширить quality corpus.
28. Измерить learning curve.
29. Проверить Coverage и Precision.
30. Провести JMH и JFR.
31. Устранить подтверждённые избыточные allocations.
32. Проверить retained heap.
33. Выполнить mutation testing.

PHASE 6 — Release validation

34. Закрыть миграцию.
35. Проверить Windows.
36. Проверить реальный SWT.
37. Выполнить полную compatibility matrix.
38. Выполнить закрытый holdout.
39. Выполнить восьмичасовой soak.
40. Выполнить пользовательскую приёмку.
41. Собрать финальный кандидатный ZIP.
42. Получить доказательства для этого commit и ZIP.
43. Выполнить Release Gate.
44. Обновить существующий PR и дорожную карту.

Если внешний блокер не позволяет завершить отдельный этап, продолжай все независимые задачи.

Не завершай работу только из-за отсутствия Windows, архива 1.1.0 или участников пользовательской приёмки.

Такие требования остаются BLOCKED, пока не получены реальные доказательства.

## 32. Итоговый отчёт

После работы предоставь:

```text
Current commit
Current artifact checksum

Implemented features
Fixed defects
Remaining defects

Original contracts:
    Implemented
    Passed
    Failed
    Blocked

Additional contracts:
    Implemented
    Passed
    Failed
    Blocked

Quality:
    Baseline 1.6.3
    Preview
    Current candidate

Coverage
Precision
Useful Coverage
Keystroke Savings
Learned Alias Recall
Historical Replay Coverage
Cold-start Function Recall

P50
P95
P99
Allocated bytes per operation
Retained plugin heap

Mutation results
Compatibility matrix
Migration status
Soak status
Holdout status
User acceptance status

Release Gate:
    READY / NOT READY

Remaining release blockers
```

Не представляй количество randomized examples как количество реализованных контрактов.

Не представляй количество исполненных тестов как количество подтверждённых требований.

Не скрывай отсутствующие доказательства.

## 33. Definition of Done

SQL Ghost Text 2.0.0 готов, если:

1. Все обязательные функциональные требования подтверждены.
2. Все 220 поведенческих контрактов имеют валидное покрытие и доказательства.
3. Пройдено независимое тестирование.
4. Подтверждено улучшение автоматизации над preview.
5. Нет регрессии качества относительно 1.6.3 по заданным метрикам.
6. Персональные алиасы и конструкции воспроизводятся автоматически.
7. Функции СУБД доступны без предварительного обучения.
8. Tab принимает полную рекомендацию.
9. Right Arrow принимает следующий SQL-токен.
10. Нет семантически неправильных подсказок в обязательных сценариях.
11. Нет повреждения текста и утечки между подключениями.
12. Нет подтверждённых утечек памяти.
13. Выполнены performance budgets.
14. Подтверждены установка и миграция.
15. Выполнена обязательная compatibility matrix.
16. Пройден восьмичасовой soak.
17. Выполнен закрытый holdout.
18. Выполнена пользовательская приёмка.
19. Release Gate возвращает READY.

Не публикуй стабильный релиз до выполнения всех обязательных критериев и согласования владельцем.

Продолжай существующий Draft PR #1. Не начинай проект заново.
