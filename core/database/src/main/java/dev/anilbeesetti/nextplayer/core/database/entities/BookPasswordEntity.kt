package dev.anilbeesetti.nextplayer.core.database.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 加密书籍（目前仅 PDF）已保存的密码。
 *
 * 独立成表的原因：书籍索引在每次扫描时会整条 upsert，密码若放在索引表里会被扫描结果覆盖。
 * 结构与 [ComicPasswordEntity] 对齐，方便以后做跨模块复用和 import。
 */
@Entity(tableName = "book_password")
data class BookPasswordEntity(
    @PrimaryKey
    @ColumnInfo(name = "path")
    val path: String,
    @ColumnInfo(name = "password")
    val password: String,
    /**
     * 文件指纹（大小 + 首尾内容哈希）。用户在 App 外移动/改名后路径会变，
     * 靠它认出同一个文件，把密码记录带过去。老数据为 null，下次打开时补算。
     */
    @ColumnInfo(name = "fingerprint")
    val fingerprint: String? = null,
)
