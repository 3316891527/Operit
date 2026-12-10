package com.ai.assistance.operit.ui.features.conversation.workspace.preview

import java.util.Locale

internal enum class WorkspaceSqliteTokenKind { KEYWORD, IDENTIFIER, LITERAL, COMMENT }

internal data class WorkspaceSqliteToken(val range: IntRange, val kind: WorkspaceSqliteTokenKind)

// 引号内的重复匹配不回溯，避免长字面量耗尽正则栈。
private val tokens = Regex(
    "--[^\\r\\n]*|/\\*[\\s\\S]*?(?:\\*/|\\z)|'(?:''|[^'])*+'|" +
        "\"(?:\"\"|[^\"])*+\"|`(?:``|[^`])*+`|\\[[^]]*]|[A-Za-z_][A-Za-z_0-9]*|[0-9]+(?:\\.[0-9]+)?|[(),]",
)
private val keywords = setOf(
    "CREATE", "TEMP", "TEMPORARY", "TABLE", "VIEW", "VIRTUAL", "INDEX", "TRIGGER", "IF", "EXISTS",
    "NOT", "NULL", "PRIMARY", "KEY", "AUTOINCREMENT", "UNIQUE", "CHECK", "DEFAULT", "FOREIGN", "REFERENCES",
    "INT", "INTEGER", "TEXT", "BLOB", "REAL", "NUMERIC", "VARCHAR", "BOOLEAN", "COLLATE", "ASC", "DESC",
    "ON", "CONFLICT", "CASCADE", "RESTRICT", "NO", "ACTION", "SET", "UPDATE", "DELETE", "INSERT", "INTO", "VALUES",
    "BEFORE", "AFTER", "INSTEAD", "OF", "FOR", "EACH", "ROW", "WHEN", "BEGIN", "END", "AS", "WITH",
    "SELECT", "FROM", "WHERE", "JOIN", "LEFT", "INNER", "GROUP", "BY", "ORDER", "LIMIT", "OFFSET", "DISTINCT",
    "CASE", "THEN", "ELSE", "IS", "IN", "AND", "OR", "WITHOUT", "ROWID", "STRICT", "GENERATED", "ALWAYS",
    "STORED", "DEFERRABLE", "INITIALLY", "DEFERRED", "IMMEDIATE", "CURRENT_TIMESTAMP",
)

internal fun workspaceSqliteSyntax(sql: String): List<WorkspaceSqliteToken> = tokens.findAll(sql).mapNotNull { token ->
    val text = token.value
    val kind = when {
        text.startsWith("--") || text.startsWith("/*") -> WorkspaceSqliteTokenKind.COMMENT
        text.first() == '\'' || text.first().isDigit() -> WorkspaceSqliteTokenKind.LITERAL
        text.first() in listOf('"', '`', '[') -> WorkspaceSqliteTokenKind.IDENTIFIER
        text.uppercase(Locale.ROOT) in keywords -> WorkspaceSqliteTokenKind.KEYWORD
        else -> null
    }
    kind?.let { WorkspaceSqliteToken(token.range, it) }
}.toList()

/** WITHOUT ROWID 只能出现在建表列定义之后，跳过字符串与注释。 */
internal fun workspaceSqliteHasRowId(sql: String): Boolean {
    val tail = tokens.findAll(sql).map { it.value }.toList().takeLastWhile { it != ")" }
        .filterNot { it.startsWith("--") || it.startsWith("/*") }
    return tail.zipWithNext().none { (first, second) -> first.equals("WITHOUT", true) && second.equals("ROWID", true) }
}
