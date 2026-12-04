# Native-template spike for #28

DBeaver CE 26.2.4 bundles five SQL templates in the SQL editor JAR. Neither a
searched CASE nor a window expression is among them. This import fixture uses
DBeaver's existing SQL template store and JFace linked editing. It is opt-in by
manual import and lives outside the plugin artifact.

In a disposable workspace, use SQL Editor → Templates in Preferences, import
`sql-snippets.xml`, and explicitly complete `sgcase` or `sgrow` inside a SELECT
expression. Replace all selected placeholders with user-chosen expressions.
Remove the test workspace afterwards. The placeholders are editable labels.
The fixture does not resolve columns or enforce dialect and caret restrictions.

For the stock and imported-template trials, start from the same editor document
and require identical final valid SQL. Count completion invocation, navigation,
typed characters and Undo separately. Verify Tab, Shift+Tab, Escape and stock
SQL Assist inside a selected field. Test with no learning history. Record cold
and warm runs separately. The success criteria in #28 still require scoped
column selection and installed-editor measurements.
