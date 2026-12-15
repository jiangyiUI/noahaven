package dev.anilbeesetti.nextplayer.core.media.index

import dev.anilbeesetti.nextplayer.core.model.BookFile
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableSharedFlow

/** 书籍白名单索引。与漫画库一致：扫描白名单目录下的 txt/epub/pdf，索引入库。 */
interface BookFileIndex {
    val entries: StateFlow<List<BookFile>?>

    /** 密码成功保存后的轻量通知，供 PDF 入口重新判定阅读器类型。 */
    val passwordChanges: SharedFlow<String> get() = EmptyPasswordChanges

    fun requestRefresh(
        whitelistRoots: Collection<String>,
        folderPath: String?,
        force: Boolean = false,
    )

    /** 立即刷新并挂起直到本次扫描完成：下拉刷新用，不受自动刷新的节流间隔限制。 */
    suspend fun refreshNow(whitelistRoots: Collection<String>, folderPath: String?)

    suspend fun find(path: String): BookFile?

    /**
     * 备份恢复后，用 Room 中的进度更新当前内存索引。
     * 只更新已存在条目的进度字段，不把不在当前书库中的路径加入浏览列表。
     */
    suspend fun reloadProgressFromDatabase()

    /** 保存阅读进度（章节 + 章节内偏移 + 百分比 + 看完标记）。 */
    suspend fun saveProgress(
        path: String,
        chapterIndex: Int,
        charOffset: Int,
        percent: Float,
        finished: Boolean,
    )

    /**
     * 只保存全书百分比、最近阅读时间和看完标记，不修改旧章节/字符坐标。
     * 默认空实现用于不支持该能力的测试假实现。
     */
    suspend fun savePercentProgress(
        path: String,
        percent: Float,
        finished: Boolean,
    ) = Unit

    /** 标记打开过（即使没翻页也记录最近阅读时间）。 */
    suspend fun touch(path: String)

    suspend fun setFinished(path: String, finished: Boolean)

    /** 重命名/移动后，把进度记录挪到新路径。 */
    suspend fun moveProgress(fromPath: String, toPath: String)

    /** 删除单本书的阅读进度。 */
    suspend fun deleteProgress(path: String)

    /**
     * 打开加密 PDF 时解析可用密码：
     * 1. 直接查 path；
     * 2. App 外改名/移动后，按文件指纹认出同一文件；
     * 3. 复用其他加密书的密码逐个试（很多 PDF 用的是同一个密码）。
     */
    suspend fun resolvePassword(path: String): String?

    /**
     * 返回可尝试的密码候选，按“路径直接保存 → 文件指纹匹配 → 其他书保存的密码”排序并去重。
     * 上层应逐个验证，全部失败后再要求用户输入。
     */
    suspend fun resolvePasswordCandidates(path: String): List<String> =
        listOfNotNull(resolvePassword(path))

    /** 保存密码（打开成功后调用）。 */
    suspend fun savePassword(path: String, password: String)

    /** 删除密码记录（已存密码失效时清掉让用户重新输）。 */
    suspend fun deletePassword(path: String)

    /** 重命名/移动后，把密码记录挪到新路径。 */
    suspend fun movePassword(fromPath: String, toPath: String)
}

private val EmptyPasswordChanges: SharedFlow<String> = MutableSharedFlow()
