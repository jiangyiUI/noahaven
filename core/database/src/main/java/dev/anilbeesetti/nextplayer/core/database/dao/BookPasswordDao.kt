package dev.anilbeesetti.nextplayer.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import dev.anilbeesetti.nextplayer.core.database.entities.BookPasswordEntity

/** 加密书籍密码表。按文件路径存取，重命名/移动时整条搬走。 */
@Dao
interface BookPasswordDao {

    @Query("SELECT password FROM book_password WHERE path = :path")
    suspend fun get(path: String): String?

    @Query("SELECT * FROM book_password WHERE path = :path")
    suspend fun getEntity(path: String): BookPasswordEntity?

    @Query("SELECT * FROM book_password")
    suspend fun getAll(): List<BookPasswordEntity>

    @Upsert
    suspend fun upsert(entity: BookPasswordEntity)

    @Upsert
    suspend fun upsertAll(entities: List<BookPasswordEntity>)

    @Query("DELETE FROM book_password WHERE path = :path")
    suspend fun delete(path: String)

    @Query("DELETE FROM book_password WHERE path IN (:paths)")
    suspend fun deleteByPaths(paths: List<String>)

    /** 重命名/移动后，把密码记录搬到新路径。 */
    @Transaction
    suspend fun move(fromPath: String, toPath: String) {
        if (fromPath == toPath) return
        val entity = getEntity(path = fromPath) ?: return
        upsert(entity = entity.copy(path = toPath))
        delete(path = fromPath)
    }
}
