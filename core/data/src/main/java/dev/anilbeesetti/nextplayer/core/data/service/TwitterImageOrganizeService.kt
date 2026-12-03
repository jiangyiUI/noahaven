package dev.anilbeesetti.nextplayer.core.data.service

import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Single

/**
 * 一键整理 /storage/emulated/0/Pictures/Twitter 下的图片：
 * 提取每张图片的前缀关键词（如 MixMico3_、LEWEI333_），
 * 在「管理图片文件夹」配置的所有图片目录的递归子文件夹中，
 * 找出含该前缀图片最多的那个子文件夹，把图片移动进去。
 */
@Single
class TwitterImageOrganizeService(
    private val preferencesRepository: PreferencesRepository,
) {

    data class OrganizeResult(
        /** 扫描到的 Twitter 图片总数 */
        val totalScanned: Int,
        /** 成功移动的文件数 */
        val moved: Int,
        /** 未匹配到任何目标文件夹（跳过）的文件数 */
        val unmatched: Int,
        /** 移动失败的文件名 */
        val failed: List<String>,
        /** 目标文件夹绝对路径 -> 移动进去的文件数 */
        val movedByTarget: Map<String, Int>,
    )

    suspend fun organize(): OrganizeResult = withContext(Dispatchers.IO) {
        val sourceDir = File(SOURCE_DIR)
        val roots = preferencesRepository.applicationPreferences.value.imageFolders
            .map { File(it) }
            .filter { it.isDirectory }

        // 候选目标目录：所有图片根目录递归得到的子目录（含根本身），排除源目录自身。
        val candidateDirs: List<File> = roots
            .flatMap { it.walkTopDown().filter { f -> f.isDirectory }.toList() }
            .distinctBy { it.absolutePath }
            .filter { it.absolutePath != sourceDir.absolutePath }

        // 目录 -> 该目录下直接子文件的「去扩展名文件名」列表（用于前缀匹配统计）。
        val dirNames: MutableMap<File, MutableList<String>> = candidateDirs.associateWithTo(
            mutableMapOf(),
        ) { dir ->
            (dir.listFiles { f -> f.isFile }?.map { it.nameWithoutExtension } ?: emptyList())
                .toMutableList()
        }

        val sourceFiles = sourceDir
            .listFiles { f -> f.isFile && f.extension.lowercase() in IMAGE_EXT }
            ?.sortedBy { it.name }
            ?: emptyList()

        var moved = 0
        var unmatched = 0
        val failed = mutableListOf<String>()
        val movedByTarget = linkedMapOf<String, Int>()

        for (file in sourceFiles) {
            val keyword = extractKeyword(file.nameWithoutExtension)
            if (keyword.isNullOrBlank()) {
                unmatched++
                continue
            }

            var bestDir: File? = null
            var bestCount = 0
            for ((dir, names) in dirNames) {
                val count = names.count { it.startsWith(keyword) }
                if (count > bestCount) {
                    bestCount = count
                    bestDir = dir
                }
            }
            val target = bestDir
            if (target == null || bestCount == 0) {
                unmatched++
                continue
            }

            val dest = File(target, file.name)
            if (moveFile(file, dest)) {
                moved++
                movedByTarget.merge(target.absolutePath, 1) { a, b -> a + b }
                // 移入后计入统计，后续同前缀文件会继续匹配到同一个文件夹。
                dirNames[target]?.add(dest.nameWithoutExtension)
            } else {
                failed.add(file.name)
            }
        }

        OrganizeResult(
            totalScanned = sourceFiles.size,
            moved = moved,
            unmatched = unmatched,
            failed = failed,
            movedByTarget = movedByTarget,
        )
    }

    /** 取第一个下划线及其之前的部分作为前缀关键词；无下划线则用文件名（去扩展名）本身。 */
    private fun extractKeyword(baseName: String): String? {
        val idx = baseName.indexOf('_')
        return if (idx < 0) baseName.ifBlank { null } else baseName.substring(0, idx + 1)
    }

    private fun moveFile(src: File, dest: File): Boolean {
        dest.parentFile?.mkdirs()
        // 同名文件直接覆盖：先删除目标，再移动。
        if (dest.exists() && !dest.delete()) return false
        if (src.renameTo(dest)) return true
        // renameTo 跨目录失败时回退为复制+删除。
        return try {
            src.inputStream().use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            }
            src.delete()
            true
        } catch (e: Exception) {
            dest.delete()
            false
        }
    }

    companion object {
        const val SOURCE_DIR = "/storage/emulated/0/Pictures/Twitter"
        val IMAGE_EXT = setOf(
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif",
        )
    }
}
