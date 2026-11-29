package dev.anilbeesetti.nextplayer.core.media.index

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 文件夹漫画（解压后的图片文件夹）扫描 + 自然排序。纯 JVM，不碰 Android 框架。 */
class FolderComicScanTest {

    private fun newRoot(): File = Files.createTempDirectory("comic-root").toFile().apply {
        deleteOnExit()
    }

    private fun File.img(name: String, bytes: Int = 1): File {
        val f = File(this, name)
        f.parentFile?.mkdirs()
        f.writeBytes(ByteArray(bytes))
        return f
    }

    @Test
    fun listFolderEntries_sortsImagesNaturallyByName() {
        val dir = newRoot()
        dir.img("10.jpg")
        dir.img("2.jpg")
        dir.img("1.jpg")
        dir.img("01.jpg")

        val names = listFolderEntries(dir.absolutePath).map { File(it.entryName).name }

        assertEquals(listOf("1.jpg", "01.jpg", "2.jpg", "10.jpg"), names)
    }

    @Test
    fun listFolderEntries_ignoresNonImagesAndSubdirectories() {
        val dir = newRoot()
        dir.img("a.png")
        dir.img("notes.txt")        // 非图片，忽略
        File(dir, "sub").mkdir()    // 子目录，忽略（递归由扫描层负责）
        dir.img(".nomedia")         // 不是图片后缀，忽略
        File(dir, "cover").mkdir()

        val names = listFolderEntries(dir.absolutePath).map { File(it.entryName).name }

        assertEquals(listOf("a.png"), names)
    }

    @Test
    fun collectComicsInFolder_findsImageFolderAsComic() {
        val root = newRoot()
        val manga = File(root, "我的漫画").apply { mkdirs() }
        manga.img("001.jpg", 10)
        manga.img("002.png", 20)
        manga.img("ignore.txt", 99)

        val found = collectComicsInFolder(root.absolutePath, root.absolutePath)

        assertEquals(1, found.size)
        val comic = found.single()
        assertEquals("我的漫画", comic.displayName)
        assertEquals(manga.absolutePath, comic.path)
        assertEquals(root.absolutePath, comic.parentPath)
        assertEquals(root.absolutePath, comic.whitelistRoot)
        assertEquals(2, comic.imageCount)
        assertEquals(30L, comic.size)
    }

    @Test
    fun collectComicsInFolder_recursesIntoNestedFolders() {
        val root = newRoot()
        // 顶层目录无图片，只当容器；里面两层都有图片 → 各自成为一本漫画
        val series = File(root, "系列").apply { mkdirs() }
        val ch1 = File(series, "第1话").apply { mkdirs(); img("1.jpg") }
        val ch2 = File(series, "第2话").apply { mkdirs(); img("1.jpg"); img("2.jpg") }

        val found = collectComicsInFolder(root.absolutePath, root.absolutePath)
            .associateBy { it.displayName }

        assertEquals(setOf("第1话", "第2话"), found.keys)
        assertEquals(1, found.getValue("第1话").imageCount)
        assertEquals(2, found.getValue("第2话").imageCount)
        assertEquals(ch1.absolutePath, found.getValue("第1话").path)
        assertEquals(ch2.absolutePath, found.getValue("第2话").path)
        // 容器目录「系列」本身没有直接图片，不应被当成漫画
        assertFalse(found.containsKey("系列"))
    }

    @Test
    fun collectComicsInFolder_folderComicAndZipCoexist() {
        val root = newRoot()
        File(root, "解压版").apply { mkdirs(); img("p1.jpg"); img("p2.jpg") }
        File(root, "archive.zip").apply { writeBytes(ByteArray(4)) } // 内容不合法，但能被识别为后缀

        val names = collectComicsInFolder(root.absolutePath, root.absolutePath)
            .map { it.displayName }
            .toSet()

        assertTrue(names.contains("解压版"))
        assertTrue(names.contains("archive.zip"))
    }

    @Test
    fun collectComicsInFolder_folderWithoutImagesIsNotComic() {
        val root = newRoot()
        File(root, "空文件夹").mkdir()
        File(root, "只有一个txt").apply { mkdir(); File(this, "readme.txt").writeText("x") }

        assertTrue(collectComicsInFolder(root.absolutePath, root.absolutePath).isEmpty())
    }

    @Test
    fun collectComicsInFolder_propagatesNoMediaHiddenToNestedFolders() {
        val root = newRoot()
        File(root, ".nomedia").writeText("")
        val hiddenManga = File(root, "隐藏漫画").apply { mkdirs(); img("1.jpg") }

        val found = collectComicsInFolder(root.absolutePath, root.absolutePath)

        assertEquals(1, found.size)
        assertTrue(found.single().noMediaHidden)
        assertEquals(hiddenManga.absolutePath, found.single().path)
    }

    @Test
    fun listFolderEntries_resolvesThroughSingleGenericWrapperFolder() {
        // 漫画名/picture/001.jpg：外层没有直接图片，但有唯一的通用图片子目录
        val root = newRoot()
        val manga = File(root, "剣道部").apply { mkdir() }
        File(manga, "picture").apply { mkdir(); img("002.jpg"); img("001.jpg") }

        val names = listFolderEntries(manga.absolutePath).map { File(it.entryName).name }

        assertEquals(listOf("001.jpg", "002.jpg"), names)
    }

    @Test
    fun collectComicsInFolder_usesOuterFolderNameWhenImagesAreInGenericWrapper() {
        val root = newRoot()
        val manga = File(root, "剣道部主将で幼馴染").apply { mkdir() }
        File(manga, "picture").apply { mkdir(); img("001.jpg"); img("002.png") }

        val found = collectComicsInFolder(root.absolutePath, root.absolutePath)

        assertEquals(1, found.size)
        val comic = found.single()
        assertEquals("剣道部主将で幼馴染", comic.displayName)
        assertEquals(manga.absolutePath, comic.path)
        assertEquals(2, comic.imageCount)
        // 被吸收掉的 picture 不应再单独冒出来
        assertFalse(found.any { it.displayName == "picture" })
    }

    @Test
    fun collectComicsInFolder_whitelistRootItselfCanBeWrapperComic() {
        // 直接把「漫画名/picture」这一层加入白名单：根目录本身也应被识别为漫画
        val root = newRoot()
        File(root, "images").apply { mkdir(); img("a.jpg"); img("b.jpg") }

        val found = collectComicsInFolder(root.absolutePath, root.absolutePath)

        assertEquals(1, found.size)
        assertEquals(root.name, found.single().displayName)
        assertEquals(root.absolutePath, found.single().path)
    }

    @Test
    fun collectComicsInFolder_wrapperStillResolvesWithExtraFiles() {
        // 通用子目录是唯一的子目录，但旁边还有 readme.txt，不应影响识别
        val root = newRoot()
        val manga = File(root, "漫画").apply { mkdir() }
        File(manga, "readme.txt").writeText("x")
        File(manga, "img").apply { mkdir(); img("1.jpg") }

        val found = collectComicsInFolder(root.absolutePath, root.absolutePath)

        assertEquals(1, found.size)
        assertEquals("漫画", found.single().displayName)
    }

    @Test
    fun collectComicsInFolder_twoSubFoldersAreNotAbsorbed() {
        // 有两个子目录时不吸收，各自含图片的子目录独立成漫画
        val root = newRoot()
        val manga = File(root, "漫画").apply { mkdir() }
        File(manga, "picture").apply { mkdir(); img("1.jpg") }
        File(manga, "extra").apply { mkdir(); img("2.jpg") }

        val names = collectComicsInFolder(root.absolutePath, root.absolutePath)
            .map { it.displayName }
            .toSet()

        assertTrue(names.contains("picture"))
        assertTrue(names.contains("extra"))
        assertFalse(names.contains("漫画"))
    }
}
