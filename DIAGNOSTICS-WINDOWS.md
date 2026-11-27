# Проверка установки SQL Ghost Text в Windows

1. В Help → About DBeaver запишите версию DBeaver. В Installation Details → Plug-ins найдите dev.sqlghost.dbeaver и его версию.
2. Откройте SQL-редактор и Preferences → SQL Ghost Text. В редакторе используйте сочетание, указанное в настройках, чтобы открыть подсказки.
3. Если установка отображается, а настройки отсутствуют, проверьте активный OSGi runtime и конфигурацию DBeaver в Help → About → Installation Details → Configuration. Найдите osgi.configuration.area и dev.sqlghost.dbeaver. Сравните активную область с p2-профилем установки.
4. Если они относятся к разным версиям DBeaver, сохраните резервную копию install-data и обратитесь к инструкции DBeaver по восстановлению установки или переустановите приложение, сохранив workspace. Не заменяйте bundles.info частичным списком. Проверяйте путь workspace и резервную копию соединений до очистки данных.
5. После восстановления заново установите архив через Help → Install New Software → Add → Archive, полностью перезапустите DBeaver и повторите проверку шагов 1–2.
