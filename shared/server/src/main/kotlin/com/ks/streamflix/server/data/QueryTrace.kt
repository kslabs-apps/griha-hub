package com.ks.streamflix.server.data

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement

/** What a measurement is told about the database: each query, and each row read from its answer. */
interface QueryTrace {
    fun query(sql: String)
    fun row()
}

internal class TracingDriver(private val inner: SqlDriver, private val trace: QueryTrace) : SqlDriver by inner {
    override fun <R> executeQuery(
        identifier: Int?,
        sql: String,
        mapper: (SqlCursor) -> QueryResult<R>,
        parameters: Int,
        binders: (SqlPreparedStatement.() -> Unit)?,
    ): QueryResult<R> {
        trace.query(sql)
        return inner.executeQuery(identifier, sql, { cursor -> mapper(Counted(cursor, trace)) }, parameters, binders)
    }

    private class Counted(private val cursor: SqlCursor, private val trace: QueryTrace) : SqlCursor by cursor {
        override fun next(): QueryResult<Boolean> = cursor.next().also { if (it.value) trace.row() }
    }
}
