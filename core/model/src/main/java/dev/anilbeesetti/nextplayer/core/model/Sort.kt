package dev.anilbeesetti.nextplayer.core.model

import kotlin.comparisons.reversed as kotlinReversed
import kotlinx.serialization.Serializable

@Serializable
data class Sort(val by: By, val order: Order) {
    @Serializable
    enum class By {
        TITLE,
        LENGTH,
        PATH,
        SIZE,
        DATE,
        /** 书架专属：按加入书架的时间（BookShelfEntry.addedAt）。 */
        SHELF_ADDED,
        /** 书架专属：按最近阅读时间（preferences.lastViewedAt 时间戳）。 */
        LAST_VIEWED,
    }

    @Serializable
    enum class Order {
        ASCENDING,
        DESCENDING,
    }

    // 自然排序算法抽到 core/model 共享（漫画页排序也复用），行为保持不变。
    private val stringComparator = naturalStringComparator

    fun videoComparator(): Comparator<Video> {
        val videoTitleComparator: Comparator<Video> = Comparator { video1, video2 ->
            return@Comparator stringComparator.compare(
                video1.displayName.lowercase(),
                video2.displayName.lowercase(),
            )
        }

        val videoPathComparator: Comparator<Video> = Comparator { video1, video2 ->
            return@Comparator stringComparator.compare(
                video1.path.lowercase(),
                video2.path.lowercase(),
            )
        }

        val comparator = when (by) {
            By.TITLE -> videoTitleComparator
            By.LENGTH -> compareBy<Video> { it.duration }.then(comparator = videoTitleComparator)
            By.PATH -> videoPathComparator
            By.SIZE -> compareBy<Video> { it.size }.then(comparator = videoTitleComparator)
            By.DATE -> compareBy<Video> { it.dateModified }.then(comparator = videoTitleComparator)
            By.SHELF_ADDED, By.LAST_VIEWED -> videoTitleComparator
        }

        return when (order) {
            Order.ASCENDING -> comparator
            Order.DESCENDING -> comparator.reversedCompat()
        }
    }

    fun audioComparator(): Comparator<AudioFile> {
        val audioTitleComparator: Comparator<AudioFile> = Comparator { audio1, audio2 ->
            return@Comparator stringComparator.compare(
                audio1.displayName.lowercase(),
                audio2.displayName.lowercase(),
            )
        }

        val audioPathComparator: Comparator<AudioFile> = Comparator { audio1, audio2 ->
            return@Comparator stringComparator.compare(
                audio1.path.lowercase(),
                audio2.path.lowercase(),
            )
        }

        val comparator = when (by) {
            By.TITLE -> audioTitleComparator

            By.LENGTH -> compareBy<AudioFile> {
                it.duration
            }.then(comparator = audioTitleComparator)

            By.PATH -> audioPathComparator

            By.SIZE -> compareBy<AudioFile> { it.size }.then(comparator = audioTitleComparator)

            By.DATE -> compareBy<AudioFile> {
                it.dateModified
            }.then(comparator = audioTitleComparator)

            By.SHELF_ADDED, By.LAST_VIEWED -> audioTitleComparator
        }

        return when (order) {
            Order.ASCENDING -> comparator
            Order.DESCENDING -> comparator.reversedCompat()
        }
    }

    fun imageComparator(): Comparator<ImageFile> {
        val titleComparator = Comparator<ImageFile> { first, second ->
            stringComparator.compare(
                first.displayName.lowercase(),
                second.displayName.lowercase(),
            )
        }
        val comparator = when (by) {
            By.TITLE -> titleComparator

            By.LENGTH -> titleComparator

            By.PATH -> Comparator { first, second ->
                stringComparator.compare(
                    first.path.lowercase(),
                    second.path.lowercase(),
                )
            }

            By.SIZE -> compareBy<ImageFile> { it.size }.then(titleComparator)

            By.DATE -> compareBy<ImageFile> { it.dateModified }.then(titleComparator)

            By.SHELF_ADDED, By.LAST_VIEWED -> titleComparator
        }
        return when (order) {
            Order.ASCENDING -> comparator
            Order.DESCENDING -> comparator.reversedCompat()
        }
    }

    fun comicComparator(): Comparator<ComicFile> {
        val titleComparator = Comparator<ComicFile> { first, second ->
            stringComparator.compare(
                first.displayName.lowercase(),
                second.displayName.lowercase(),
            )
        }
        val comparator = when (by) {
            By.TITLE, By.LENGTH -> titleComparator

            By.PATH -> Comparator { first, second ->
                stringComparator.compare(
                    first.path.lowercase(),
                    second.path.lowercase(),
                )
            }

            By.SIZE -> compareBy<ComicFile> { it.size }.then(titleComparator)

            By.DATE -> compareBy<ComicFile> { it.dateModified }.then(titleComparator)

            By.SHELF_ADDED, By.LAST_VIEWED -> titleComparator
        }
        return when (order) {
            Order.ASCENDING -> comparator
            Order.DESCENDING -> comparator.reversedCompat()
        }
    }

    fun bookComparator(): Comparator<BookFile> {
        val titleComparator = Comparator<BookFile> { first, second ->
            stringComparator.compare(
                first.title.lowercase(),
                second.title.lowercase(),
            )
        }
        val comparator = when (by) {
            By.TITLE, By.LENGTH -> titleComparator

            By.PATH -> Comparator { first, second ->
                stringComparator.compare(
                    first.path.lowercase(),
                    second.path.lowercase(),
                )
            }

            By.SIZE -> compareBy<BookFile> { it.size }.then(titleComparator)

            By.DATE -> compareBy<BookFile> { it.dateModified }.then(titleComparator)

            By.SHELF_ADDED, By.LAST_VIEWED -> titleComparator
        }
        return when (order) {
            Order.ASCENDING -> comparator
            Order.DESCENDING -> comparator.reversedCompat()
        }
    }

    fun folderComparator(): Comparator<Folder> {
        val folderNameComparator: Comparator<Folder> = Comparator { folder1, folder2 ->
            return@Comparator stringComparator.compare(
                folder1.name.lowercase(),
                folder2.name.lowercase(),
            )
        }

        val folderPathComparator: Comparator<Folder> = Comparator { folder1, folder2 ->
            return@Comparator stringComparator.compare(
                folder1.path.lowercase(),
                folder2.path.lowercase(),
            )
        }

        val comparator = when (by) {
            By.TITLE -> folderNameComparator

            By.LENGTH -> compareBy<Folder> {
                it.totalDuration
            }.then(comparator = folderNameComparator)

            By.PATH -> folderPathComparator

            By.SIZE -> compareBy<Folder> { it.totalSize }.then(comparator = folderNameComparator)

            By.DATE -> compareBy<Folder> { it.dateModified }.then(comparator = folderNameComparator)

            By.SHELF_ADDED, By.LAST_VIEWED -> folderNameComparator
        }

        return when (order) {
            Order.ASCENDING -> comparator
            Order.DESCENDING -> comparator.reversedCompat()
        }
    }

    fun networkFileComparator(): Comparator<NetworkFile> {
        val nameComparator = Comparator<NetworkFile> { first, second ->
            stringComparator.compare(
                first.name.lowercase(),
                second.name.lowercase(),
            )
        }
        val comparator = when (by) {
            By.TITLE, By.LENGTH -> nameComparator

            By.PATH -> Comparator<NetworkFile> { first, second ->
                stringComparator.compare(
                    first.path.lowercase(),
                    second.path.lowercase(),
                )
            }

            By.SIZE -> compareBy<NetworkFile> { it.size }.then(comparator = nameComparator)

            By.DATE -> compareBy<NetworkFile> {
                it.modified ?: 0L
            }.then(comparator = nameComparator)

            By.SHELF_ADDED, By.LAST_VIEWED -> nameComparator
        }.thenBy { it.path }
        val orderedComparator = when (order) {
            Order.ASCENDING -> comparator
            Order.DESCENDING -> comparator.reversedCompat()
        }
        // Keep folders first regardless of the selected sort direction.
        return compareByDescending<NetworkFile> {
            it.isDirectory
        }.then(comparator = orderedComparator)
    }

}

fun <T> Comparator<T>.reversedCompat(): Comparator<T> = kotlinReversed()
