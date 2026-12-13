/*
 * Mello · Tubio/Convx Music integration, GPL-3.0.
 */
package com.convx.music.db

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.convx.music.di.MusicStoreLease
import java.io.File

/**
 * Preserve Room's normal schema, callbacks and migrations. The physical name is scoped before
 * construction, and stale DAOs cannot cause a closed SQLite helper to open the file again.
 * The storage directory is checked on the worker opening the database, not on every query.
 */
internal class OwnedRoomFactory(
    private val lease: MusicStoreLease,
    private val noBackup: File,
) : SupportSQLiteOpenHelper.Factory {
    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        lease.requireCurrent()
        val path = lease.roomTarget(noBackup)
        require(configuration.name == path.absolutePath) { "Unexpected Music database target" }
        val inner = FrameworkSQLiteOpenHelperFactory().create(configuration)
        return object : SupportSQLiteOpenHelper by inner {
            private var checked = false

            @Synchronized
            private fun access(open: () -> SupportSQLiteDatabase): SupportSQLiteDatabase {
                lease.requireCurrent()
                if (!checked) {
                    val expected = lease.checkedRoom(noBackup)
                    val resolved = configuration.context.getDatabasePath(path.absolutePath)
                    check(resolved.canonicalFile == expected.canonicalFile) { "Music database path mismatch" }
                }
                lease.requireCurrent()
                val database = open()
                if (!checked) {
                    if (database.path?.let { File(it).canonicalFile } != path.canonicalFile) {
                        inner.close()
                        error("Unexpected opened Music database")
                    }
                    checked = true
                }
                lease.requireCurrent()
                return database
            }

            override val writableDatabase: SupportSQLiteDatabase
                get() = access { inner.writableDatabase }

            override val readableDatabase: SupportSQLiteDatabase
                get() = access { inner.readableDatabase }

            @Synchronized
            override fun close() {
                checked = false
                inner.close()
            }
        }
    }
}
