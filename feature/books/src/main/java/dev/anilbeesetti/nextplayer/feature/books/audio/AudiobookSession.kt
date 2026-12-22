package dev.anilbeesetti.nextplayer.feature.books.audio

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import dev.anilbeesetti.nextplayer.feature.books.model.BookContent
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 迷你条 / 通知栏展示所需的书籍元数据，由阅读器在内容加载后写入。 */
data class AudiobookMeta(
    val path: String,
    val title: String,
    val author: String?,
    val coverFile: File?,
)

/**
 * 听书进程级单例：阅读器退出（路由出栈 / 切到别的 tab）后 [AudiobookController] 与朗读都保留，
 * 由前台 [AudiobookService] 承载后台播放、通知栏与熄屏保活，UI 侧通过 [state] 驱动胶囊 / 全局迷你条。
 */
object AudiobookSession {

    @Volatile
    private var initialized = false

    private lateinit var appContext: Context
    private lateinit var scope: CoroutineScope

    /** 阅读器 UI 当前是否在前台组合中：为 true 时全局迷你条隐藏（阅读器内改用页脚胶囊 / 面板）。 */
    private val _readerActive = MutableStateFlow(false)
    val readerActive: StateFlow<Boolean> = _readerActive.asStateFlow()

    /** 全局迷你条点击「展开」后置 true，阅读器组合后消费并打开听书面板。 */
    private val _pendingExpand = MutableStateFlow(false)
    val pendingExpand: StateFlow<Boolean> = _pendingExpand.asStateFlow()

    @Volatile
    var meta: AudiobookMeta? = null
        private set

    lateinit var controller: AudiobookController
        private set

    val state: StateFlow<AudiobookState> get() = controller.state

    fun init(context: Context): AudiobookController {
        if (initialized) return controller
        synchronized(this) {
            if (initialized) return controller
            appContext = context.applicationContext
            val createdController = AudiobookController(appContext)
            controller = createdController
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

            // 会话激活的边沿拉起前台服务；服务自己在 sessionActive=false 时停止。
            scope.launch {
                var serviceStarted = false
                createdController.state.collect { value ->
                    if (value.sessionActive) {
                        if (!serviceStarted) {
                            val started = runCatching {
                                val intent = Intent(appContext, AudiobookService::class.java)
                                    .setAction(AudiobookService.ACTION_START)
                                ContextCompat.startForegroundService(appContext, intent)
                            }.isSuccess
                            serviceStarted = started
                        }
                    } else {
                        serviceStarted = false
                    }
                }
            }
            initialized = true
        }
        return controller
    }

    fun setReaderActive(active: Boolean) {
        _readerActive.value = active
    }

    fun onContent(content: BookContent) {
        meta = AudiobookMeta(
            path = content.path,
            title = content.title,
            author = content.author,
            coverFile = content.coverFile,
        )
        controller.attach(content)
    }

    fun requestExpand() {
        _pendingExpand.value = true
    }

    fun consumeExpand() {
        _pendingExpand.value = false
    }

    /**
     * 打开书籍阅读器入口时调用：若听书会话正在朗读另一本书，按互斥规则直接结束听书。
     * 同一路径（旋转 / 重组 / 从迷你条回到同一本书）不打断。
     * 漫画、图片走独立导航图，不会调用这里。
     */
    fun onReaderBookOpened(path: String) {
        if (!initialized) return
        val activePath = controller.activeBookPath() ?: return
        if (activePath != path) controller.stop()
    }
}
