# Package E — производительность, память и lifecycle

Сравнивались baseline `20d8f7a0148969351524777f86a0e9b2b2108ed6` и кандидат `18e8cc9b5aeefa1fde11077d63e14f638cf93dcb`. Финальная проверка относится к коду кандидата. Коммит этого отчёта добавляет документацию и ссылки на доказательства.

| Этап | Commit | Изменение |
|---|---|---|
| 012A | `693262e7e16a0e52c098f805b8ff438419e53b2e` | Разделил длинный документ и длинный активный statement, добавил счётчики полезных ответов. |
| 012B | `39c72a6faeb3c30827b3a47ff8197475a5f2d4e7` | Переиспользовал неизменяемый полный список Trie, убрал временные коллекции и копирование текста при поиске границы statement. Вынес отсечение по длине перед разбором. |
| 012C | `18e8cc9b5aeefa1fde11077d63e14f638cf93dcb` | Отмена удаляет устаревший metadata load из очереди. На редактор остаётся максимум одна ожидающая задача. Добавлены диагностические счётчики и проверки удаления истории из индексов. |

SHA-256 экспериментальных JAR: baseline `9ad2f68bf24ef8d9a7c87ad6210257982e8489df44d130b3cd4886a3daefd05c`, candidate `b2566900ab8c2dedff6982b633a0f68db2be8180706b731c1c9dee4d22f08417`. Сырые отчёты JMH, JFR, JUnit, mutation и replay в `/tmp/package-e/final`. Baseline allocation JFR в `/tmp/package-e/baseline/profile`.

## JMH 1.37

Apple M3 Pro, 18 GiB, macOS 26.6, Java 21.0.7, DBeaver CE 26.2.4. Одинаковые сценарии и JVM `-Xms256m -Xmx1024m`. Один fork, один поток, два прогрева по 1 с, 5–18 с SampleTime и 3 с Throughput на сценарий. Все сценарии использовали 1 000 наблюдений. Крупный каталог содержит 100 000 объектов. В таблице baseline → кандидат и относительное изменение. Throughput измерен отдельным прогоном.

| Workload | Кеш | P50, мс | P95, мс | P99, мс | Mean, мс | Ops/s | B/op | Samples | Полезные ответы |
|---|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Autocomplete, 1 000 объектов | warm | 0.0698 → 0.0438 (-37.2%) | 0.0762 → 0.0480 (-37.0%) | 0.1032 → 0.0552 (-46.5%) | 0.0720 → 0.0449 (-37.7%) | 13,653 → 22,491 (+64.7%) | 170,451 → 122,450 (-28.2%) | 69,384 → 55,972 | 100.00% → 100.00% |
| Autocomplete, 100 000 объектов | warm | 2.5149 → 0.0440 (-98.3%) | 2.7116 → 0.0475 (-98.2%) | 3.1252 → 0.0513 (-98.4%) | 2.5434 → 0.0449 (-98.2%) | 393 → 22,266 (+5560.4%) | 4,605,914 → 122,833 (-97.3%) | 2,359 → 67,155 | 100.00% → 100.00% |
| Exact replay | warm | 0.0193 → 0.0191 (-0.7%) | 0.0212 → 0.0208 (-1.5%) | 0.0241 → 0.0234 (-2.8%) | 0.0197 → 0.0195 (-1.0%) | 50,980 → 50,943 (-0.1%) | 52,953 → 52,433 (-1.0%) | 152,396 → 153,891 | 100.00% → 100.00% |
| Normalized templates | warm | 0.0501 → 0.0504 (+0.5%) | 0.0564 → 0.0543 (-3.9%) | 0.0610 → 0.0584 (-4.3%) | 0.0514 → 0.0509 (-0.9%) | 19,834 → 19,683 (-0.8%) | 82,386 → 79,793 (-3.1%) | 116,754 → 117,875 | 100.00% → 100.00% |
| Function completion | warm | 0.0046 → 0.0046 (-1.0%) | 0.0056 → 0.0056 (-0.9%) | 0.0062 → 0.0062 (+0.0%) | 0.0049 → 0.0051 (+5.2%) | 192,124 → 206,038 (+7.2%) | 19,392 → 19,024 (-1.9%) | 155,897 → 157,431 | 100.00% → 100.00% |
| Cold metadata response | cold | 0.0062 → 0.0062 (+0.0%) | 0.0070 → 0.0067 (-4.2%) | 0.0081 → 0.0078 (-3.1%) | 0.0065 → 0.0064 (-0.9%) | 161,085 → 156,230 (-3.0%) | 11,400 → 10,896 (-4.4%) | 117,570 → 117,626 | 0.00% → 0.00% |
| 100 КБ документ, короткий statement | warm | 6.5372 → 3.1334 (-52.1%) | 7.2958 → 3.2399 (-55.6%) | 8.6868 → 3.3574 (-61.4%) | 6.6131 → 3.1479 (-52.4%) | 156 → 305 (+95.7%) | 7,106,939 → 224,108 (-96.8%) | 2,267 → 4,765 | 100.00% → 100.00% |
| Активный statement 100 КБ | отказ | 1.372160 → 0.000000 (-100.0%) | 1.511424 → 0.000042 (-100.0%) | 1.585152 → 0.000042 (-100.0%) | 1.401352 → 0.000017 (-100.0%) | 729 → 317,745,160 (+43586823.9%) | 100,688 → 0 (-100.0%) | 12,835 → 466,667 | 0.00% → 0.00% |
| Активный statement 1 МБ | отказ | 13.697024 → 0.000000 (-100.0%) | 14.548992 → 0.000042 (-100.0%) | 15.073116 → 0.000042 (-100.0%) | 13.846711 → 0.000016 (-100.0%) | 71 → 319,912,771 (+450488101.5%) | 1,000,734 → 0 (-100.0%) | 1,300 → 468,658 | 0.00% → 0.00% |

Кандидат прошёл бюджеты P50/P95/P99 ≤ 10/30/50 мс с ≥1 000 сэмплов в каждой паре. Baseline 1 МБ превышал бюджет P50. На 100 000 объектах результат 122 833 B/op при цели 1 500 000. На длинном документе результат 224 108 B/op при цели 2 500 000. Набор объектов и правила подбора кандидатов одинаковы. Тёплые сценарии с ожидаемой вставкой дали 100% полезных ответов на обоих коммитах. Cold metadata измеряет ответ до загрузки метаданных. Строки 100 КБ и 1 МБ измеряют безопасный ранний выход сверх окна анализа. Результаты кандидата здесь около разрешения таймера, поэтому проценты и throughput показывают поведение микробенчмарка этой проверки длины.

## JFR allocation hotspots

Отдельные 12-секундные прогоны длинного документа с JFR profiler. Байты — сумма весов `jdk.ObjectAllocationSample` по указанным стекам. Доля считается от всех таких событий workload на соответствующей ревизии. Суммы в таблицах зависят от количества операций за время записи. Для сравнения на операцию используется JMH `gc.alloc.rate.norm`.

### Baseline

Оценка JFR по весам событий JMH worker в `metadataPrediction`: 14,119,802,016 байт.

| Класс | Метод аллокации | Байты (оценка) | Доля | Стек, до 7 кадров |
|---|---|---:|---:|---|
| `Object[]` | `Arrays.copyOf` | 5,278,774,208 | 37.39% | `java.util.Arrays.copyOf` → `java.util.ArrayList.toArray` → `java.util.ArrayList.addAll` → `dev.sqlghost.IdentifierIndex.matching` → `dev.sqlghost.PredictionWorkload.lambda$suggest$2` → `dev.sqlghost.PredictionWorkload$$Lambda+0x000000080012ed80.1394982866.apply` → `dev.sqlghost.PredictionEngine.predict` |
| `byte[]` | `Arrays.copyOfRangeByte` | 1,841,384,336 | 13.04% | `java.util.Arrays.copyOfRangeByte` → `java.util.Arrays.copyOfRange` → `java.lang.StringLatin1.newString` → `java.lang.String.substring` → `java.lang.String.subSequence` → `java.util.regex.Matcher.getSubSequence` → `java.util.regex.Matcher.group` |
| `java.lang.String` | `StringLatin1.newString` | 1,687,720,928 | 11.95% | `java.lang.StringLatin1.newString` → `java.lang.String.substring` → `java.lang.String.subSequence` → `java.util.regex.Matcher.getSubSequence` → `java.util.regex.Matcher.group` → `java.util.regex.Matcher.group` → `dev.sqlghost.SqlCompletionContext.activeStatement` |
| `Object[]` | `Arrays.copyOf` | 1,576,279,200 | 11.16% | `java.util.Arrays.copyOf` → `java.util.ArrayList.grow` → `java.util.ArrayList.addAll` → `dev.sqlghost.IdentifierIndex.matching` → `dev.sqlghost.PredictionWorkload.lambda$suggest$2` → `dev.sqlghost.PredictionWorkload$$Lambda+0x000000080012ed80.1394982866.apply` → `dev.sqlghost.PredictionEngine.predict` |
| `Object[]` | `ImmutableCollections$SetN.<init>` | 1,156,291,432 | 8.19% | `java.util.ImmutableCollections$SetN.<init>` → `java.util.Set.of` → `dev.sqlghost.SqlCompletionContext.activeStatement` → `dev.sqlghost.SqlCompletionContext.activeStatement` → `dev.sqlghost.PredictionWorkload.suggest` → `dev.sqlghost.PredictionBenchmark.suggest` → `dev.sqlghost.PredictionBenchmark.metadataPrediction` |
| `byte[]` | `Unsafe.allocateUninitializedArray` | 653,626,128 | 4.63% | `jdk.internal.misc.Unsafe.allocateUninitializedArray` → `java.lang.StringConcatHelper.newArray` → `java.lang.StringConcatHelper.simpleConcat` → `java.lang.invoke.DirectMethodHandle$Holder.invokeStatic` → `java.lang.invoke.LambdaForm$MH+0x0000000800135800.14554670.invoke` → `java.lang.invoke.Invokers$Holder.linkToTargetMethod` → `dev.sqlghost.PredictionWorkload.suggest` |
| `Object[]` | `ImmutableCollections.listFromArray` | 568,608,176 | 4.03% | `java.util.ImmutableCollections.listFromArray` → `java.util.List.of` → `java.util.ImmutableCollections.listCopy` → `java.util.List.copyOf` → `dev.sqlghost.IdentifierIndex.matching` → `dev.sqlghost.PredictionWorkload.lambda$suggest$2` → `dev.sqlghost.PredictionWorkload$$Lambda+0x000000080012ed80.1394982866.apply` |
| `Object[]` | `Set.of` | 435,629,024 | 3.09% | `java.util.Set.of` → `dev.sqlghost.SqlCompletionContext.activeStatement` → `dev.sqlghost.SqlCompletionContext.activeStatement` → `dev.sqlghost.PredictionWorkload.suggest` → `dev.sqlghost.PredictionBenchmark.suggest` → `dev.sqlghost.PredictionBenchmark.metadataPrediction` → `dev.sqlghost.jmh_generated.PredictionBenchmark_metadataPrediction_jmhTest.metadataPrediction_sample_jmhStub` |
| `Object[]` | `Arrays.copyOf` | 319,403,872 | 2.26% | `java.util.Arrays.copyOf` → `java.util.ArrayList.toArray` → `java.util.ImmutableCollections.listCopy` → `java.util.List.copyOf` → `dev.sqlghost.IdentifierIndex.matching` → `dev.sqlghost.PredictionWorkload.lambda$suggest$2` → `dev.sqlghost.PredictionWorkload$$Lambda+0x000000080012ed80.1394982866.apply` |
| `java.util.stream.DoublePipeline$Head` | `StreamSupport.doubleStream` | 195,352,280 | 1.38% | `java.util.stream.StreamSupport.doubleStream` → `java.util.Arrays.stream` → `java.util.Arrays.stream` → `dev.sqlghost.HistoryIndex.read` → `dev.sqlghost.HistoryIndex.prefixCounts` → `dev.sqlghost.HistoryIndex.lookup` → `dev.sqlghost.PredictionEngine.distribution` |

### Candidate

Оценка JFR по весам событий JMH worker в `metadataPrediction`: 753,537,576 байт.

| Класс | Метод аллокации | Байты (оценка) | Доля | Стек, до 7 кадров |
|---|---|---:|---:|---|
| `dev.sqlghost.PredictionEngine$Candidate` | `PredictionEngine.candidates` | 183,528,376 | 24.36% | `dev.sqlghost.PredictionEngine.candidates` → `dev.sqlghost.PredictionWorkload.lambda$suggest$2` → `dev.sqlghost.PredictionWorkload$$Lambda+0x00000008001352d8.2019074641.apply` → `dev.sqlghost.PredictionEngine.predict` → `dev.sqlghost.PredictionWorkload.suggest` → `dev.sqlghost.PredictionWorkload.suggest` → `dev.sqlghost.PredictionBenchmark.suggest` |
| `int[]` | `Pattern$BnM.optimize` | 57,141,776 | 7.58% | `java.util.regex.Pattern$BnM.optimize` → `java.util.regex.Pattern.compile` → `java.util.regex.Pattern.<init>` → `java.util.regex.Pattern.compile` → `java.util.regex.Pattern.matches` → `java.lang.String.matches` → `dev.sqlghost.PredictionEngine.isPlaceholder` |
| `byte[]` | `Unsafe.allocateUninitializedArray` | 32,166,104 | 4.27% | `jdk.internal.misc.Unsafe.allocateUninitializedArray` → `java.lang.StringConcatHelper.newArray` → `java.lang.StringConcatHelper.simpleConcat` → `java.lang.invoke.DirectMethodHandle$Holder.invokeStatic` → `java.lang.invoke.LambdaForm$MH+0x0000000800133000.601953065.invoke` → `java.lang.invoke.Invokers$Holder.linkToTargetMethod` → `dev.sqlghost.PredictionWorkload.suggest` |
| `[Z` | `Pattern$BitClass.<init>` | 24,888,848 | 3.30% | `java.util.regex.Pattern$BitClass.<init>` → `java.util.regex.Pattern.clazz` → `java.util.regex.Pattern.sequence` → `java.util.regex.Pattern.expr` → `java.util.regex.Pattern.compile` → `java.util.regex.Pattern.<init>` → `java.util.regex.Pattern.compile` |
| `int[]` | `Pattern.compile` | 20,072,664 | 2.66% | `java.util.regex.Pattern.compile` → `java.util.regex.Pattern.<init>` → `java.util.regex.Pattern.compile` → `java.util.regex.Pattern.matches` → `java.lang.String.matches` → `dev.sqlghost.PredictionEngine.isPlaceholder` → `dev.sqlghost.PredictionEngine.semanticValid` |
| `[D` | `DoublePipeline.lambda$sum$1` | 14,127,720 | 1.87% | `java.util.stream.DoublePipeline.lambda$sum$1` → `java.util.stream.DoublePipeline$$Lambda+0x0000000800158830.1383915600.get` → `java.util.stream.ReduceOps$13ReducingSink.begin` → `java.util.stream.AbstractPipeline.copyInto` → `java.util.stream.AbstractPipeline.wrapAndCopyInto` → `java.util.stream.ReduceOps$ReduceOp.evaluateSequential` → `java.util.stream.AbstractPipeline.evaluate` |
| `[D` | `HistoryIndex.read` | 11,110,424 | 1.47% | `dev.sqlghost.HistoryIndex.read` → `dev.sqlghost.HistoryIndex.lookup` → `dev.sqlghost.PredictionEngine.distribution` → `dev.sqlghost.PredictionEngine.distribution` → `dev.sqlghost.PredictionWorkload.lambda$suggest$2` → `dev.sqlghost.PredictionWorkload$$Lambda+0x00000008001352d8.2019074641.apply` → `dev.sqlghost.PredictionEngine.predict` |
| `int[]` | `Matcher.<init>` | 10,914,824 | 1.45% | `java.util.regex.Matcher.<init>` → `java.util.regex.Pattern.matcher` → `java.util.regex.Pattern.matches` → `java.lang.String.matches` → `dev.sqlghost.PredictionEngine.isPlaceholder` → `dev.sqlghost.PredictionEngine.semanticValid` → `dev.sqlghost.PredictionEngine.distribution` |
| `java.util.stream.ReduceOps$13ReducingSink` | `ReduceOps$16.makeSink` | 10,018,784 | 1.33% | `java.util.stream.ReduceOps$16.makeSink` → `java.util.stream.ReduceOps$16.makeSink` → `java.util.stream.ReduceOps$ReduceOp.evaluateSequential` → `java.util.stream.AbstractPipeline.evaluate` → `java.util.stream.DoublePipeline.collect` → `java.util.stream.DoublePipeline.sum` → `dev.sqlghost.HistoryIndex.read` |
| `int[]` | `Matcher.<init>` | 10,017,928 | 1.33% | `java.util.regex.Matcher.<init>` → `java.util.regex.Pattern.matcher` → `dev.sqlghost.HistoryIndex.tokenize` → `dev.sqlghost.PredictionEngine.validatedInsertion` → `dev.sqlghost.PredictionEngine.validInsertion` → `dev.sqlghost.PredictionEngine.predict` → `dev.sqlghost.PredictionWorkload.suggest` |

## Профили памяти

Каждый профиль работал 30 с. Число запросов в пакете моделирует число редакторов. Пакеты выполнялись последовательно в headless JVM. Fixture использует одно FK ребро на подключение. 128/7/6 — лимиты записей кеша, ожидающих metadata loads и задач в очереди соответственно. Числа пиков получены из сэмплов.

| Профиль | Входящие / сохранённые / индексированные наблюдения | Объекты / запросы на пакет | Токены / n-gram rows | Exact / template | Граф вершины / рёбра | Журнал, Б | Cached / pending / queued | Threads |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| SMALL | 1,000 / 1,000 / 1,000 | 1,000 / 1 | 1,003 / 10 | 1,000 / 1,000 | 2 / 1 | 88,520 | 128 / 1 / 1 | 9 |
| MEDIUM | 10,000 / 10,000 / 10,000 | 10,000 / 5 | 10,015 / 50 | 10,000 / 10,000 | 10 / 5 | 898,520 | 128 / 5 / 5 | 9 |
| LARGE | 100,000 / 10,000 / 10,000 | 100,000 / 20 | 10,060 / 200 | 10,000 / 10,000 | 40 / 20 | 910,030 | 128 / 7 / 6 | 9 |

| Профиль | JVM heap до / после GC / max post-GC, MiB | GC P95 / P99 / max, мс (N) | B/op | All-thread MiB/s | Полезные / всего | Ошибки |
|---|---:|---:|---:|---:|---:|---:|
| SMALL | 0.95 / 17.20 / 18.18 | 7.740 / 7.740 / 7.740 (5) | 154,668 | 3.05 | 616 / 616 | 0 |
| MEDIUM | 0.95 / 37.61 / 37.61 | 18.606 / 18.606 / 18.606 (15) | 121,581 | 10.42 | 2,680 / 2,680 | 0 |
| LARGE | 0.95 / 57.16 / 57.16 | 37.550 / 37.550 / 37.550 (15) | 123,113 | 31.24 | 7,739 / 7,740 | 0 |

GC включает принудительные сборки для post-GC сэмплов и heap dump. P99 коротких профилей с малым N совпадает с максимумом.

Heap dumps сняты через `jcmd GC.heap_dump`. Таблица MAT 1.17.0 показывает точный retained size экземпляров указанных типов в headless JVM. Значения отдельных экземпляров могут пересекаться. Бюджеты установленного плагина 32/128/256 MiB остаются BLOCKED без снимков из DBeaver/SWT. [MAT batch mode](https://help.eclipse.org/latest/topic/org.eclipse.mat.ui.help/tasks/batch.html)

| Профиль | HistoryIndex | IdentifierIndex | PredictionHistoryFile | CompletionCache | SchemaGraph |
|---|---:|---:|---:|---:|---:|
| SMALL | 1,623,688 Б | 250,520 Б | 220,472 Б | 13,984 Б | 2,224 Б |
| MEDIUM | 16,212,040 Б | 2,518,520 Б | 2,216,872 Б | 13,728 Б | 10,480 Б |
| LARGE | 16,756,664 Б | 25,198,520 Б | 2,219,416 Б | 12,792 Б | 41,504 Б |

## 30-минутный LARGE headless soak

Команда `SQL_GHOST_SOAK_SECONDS=1800 ./test.sh soak LARGE`. Измерено 1,800.005 с, 460,940 предсказаний, полезных 460,934 (99.9987%), ошибок 0. Аллокации 122,354 B/op и 30.92 MiB/с по всем потокам. Пики cache/pending/queued 128/7/6 и 10 потоков JVM. GC P95/P99/max 35.448/48.045/51.517 мс при N=395.

Post-GC heap, 31 сэмпл по минутам и в конце, MiB. Первое/последнее 57.125/57.333, минимум/максимум 57.125/57.478. После 5-й минуты диапазон 57.146–57.478 MiB, разница медиан первых и последних пяти сэмплов этого участка +0.187 MiB. В ряду есть снижения, монотонного роста нет.

Сэмплы MiB: 57.125, 57.146, 57.147, 57.147, 57.146, 57.147, 57.147, 57.146, 57.147, 57.147, 57.146, 57.148, 57.146, 57.148, 57.148, 57.148, 57.478, 57.331, 57.331, 57.332, 57.331, 57.332, 57.333, 57.334, 57.333, 57.335, 57.333, 57.335, 57.334, 57.333, 57.333.

Входящий журнал заполнен до прогрева. Soak проверяет предсказания и смену ключей metadata cache после достижения лимитов. Непрерывный production ingest, реальный SWT lifecycle и 8-часовой release soak остаются отдельными проверками.

## Реальный lifecycle в DBeaver/SWT

Изолированный DBeaver CE 26.2.4, Linux ARM64, Xvfb, Java 21.0.13, SQLite 3.54.1. P2 director проверил установку, удаление и повторную установку. SHA-256 ZIP кандидата `2b290dc63e5dea6309fb0cb931762a1a941c60651d68daad322d8fda031b6b43`, baseline `9b50ae995222bc8b583c7f4bff764223fd5e1ae7c960973aea304f55696adfdf`. Пробы выполнялись на установленных артефактах в отдельных рабочих областях.

| Проверка | Результат |
|---|---|
| Открытие, ввод и закрытие SQL-редактора | Кандидат показал ghost text после `SELECT`. Prediction worker ушёл при закрытии обеих вкладок. После GC остались 2 экземпляра `SQLEditor` и 2 `GhostTextAddIn` после двух закрытий. Baseline сохранил по 1 экземпляру после одного закрытия. **CT-138 FAIL.** |
| Цепочка удержания | MAT в обоих дампах показал `ToolBarManagerRenderer → IdentityHashMap → SQLEditor$2 → SQLEditor → addIns → GhostTextAddIn`. Удержание начинается в toolbar renderer DBeaver/Eclipse и воспроизводится на baseline. |
| Смена контекста | В SQLite popup предложил `Artist` для `SELECT * FROM Ar`. После смены источника на None тот же popup показал «No matching suggestions». |
| Disconnect | DBeaver подтвердил отключение SQLite. `JDBC4Connection` исчез из live class histogram. Обе строки `CompletionCache.Entry` пережили disconnect. **CT-139 PARTIAL.** |
| Остановка bundle | В Equinox bundle перешёл `ACTIVE → RESOLVED`. Из thread dump ушли feedback, history и два metadata worker. Из live class histogram ушли обе cache entry. DBeaver завершил обычный выход с кодом 0 в отдельной пробе. |

Артефакты Linux/SWT и MAT локально в `/tmp/package-e/swt/results`, `/tmp/package-e/swt-baseline/results` и `/tmp/package-e/mat`. Замеры профилей SMALL/MEDIUM/LARGE остаются headless. Runtime-проба покрывает один SQLite-сценарий и закрытие редакторов на Linux.

## Контракты

Суммарная матрица по 220 контрактам: **48 PASS, 39 PARTIAL, 132 BLOCKED, 1 FAIL.** Это статусы traceability. Они не заменяют результат полного Release Gate.

- CT-131–134, CT-136–137, CT-139–142, CT-144–145 — PARTIAL. Есть пробы JVM, headless тесты ограничений и SQLite/SWT свидетельство disconnect. Условия и оставшиеся блокеры указаны в матрице.
- CT-135 и CT-143 — BLOCKED. Нужны длительное обновление графа и проверка регистрации слушателей при закрытии подключений.
- CT-138 — FAIL. DBeaver удерживает закрытый SQL-редактор, даже когда его prediction worker завершается.

## Регрессии и качество

- `standard`: JUnit/jqwik 126 PASS, 0 FAIL, 1 SKIPPED. Python 22 PASS. `acceptance`: 126 PASS, 0 FAIL, 1 SKIPPED. Единственный пропуск — OSGi preference fixture LEARN-007.
- Mutation: 20/30 обнаружены, 10 BLOCKED, 0 переживших исполнимых мутаций. MUT-13 и MUT-16 требуют SWT lifecycle oracle. MUT-19–23 и MUT-27–29 требуют исполнимых мутаций и oracle.
- Открытый синтетический replay `public-v1`: кандидат и baseline совпали по всем 12 строкам validation/open-test. Для open-test без истории precision 1,00, coverage и useful coverage 0,60, экономия Tab 0,2045. При 1–10 исполнениях на сценарий precision, coverage и useful coverage 1,00, экономия Tab 0,9300. Divergent 0, cold-start function recall 1,00. Alias recall и historical replay coverage после обучения 1,00. Закрытый holdout остаётся отдельной проверкой.
- Бюджеты и обязательные сценарии зафиксированы существующим release manifest. Отчёт подтверждает результаты headless диагностики. Отдельного подтверждения требуют бюджеты retained heap установленного плагина, слушатели после disconnect, непрерывное поступление feedback/graph updates и 8-часовой release soak.
- У runtime остаются открытые вопросы об очереди `FeedbackCollector` и долговременном росте каталога `SchemaGraph`. Тест подтвердил лимиты очереди предсказаний и кеша метаданных в заявленном сценарии. Удержание закрытых SWT-редакторов подтверждено на Linux. Закрытый holdout и кроссплатформенный lifecycle требуют отдельной проверки.
