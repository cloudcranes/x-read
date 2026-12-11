package com.alanmaster.xread.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Some decrypted episode files contain zero padding inside MP4 sample-entry
 * boxes. MediaPlayer tolerates it, but Media3's strict MP4 parser rejects
 * `childAtomSize must be positive`. Trim the trailing zero children into a
 * cache copy before handing the file to ExoPlayer.
 */
internal object Mp4Sanitizer {
    private const val TAG = "DramaPlayer"

    /** 单集上限 512 MiB：超过就直接返回原路径，绝不把整个文件读进内存导致 OOM。 */
    private const val MAX_BYTES = 512L * 1024 * 1024

    // 单线程串行处理，避免多集同时 sanitize 时争 IO / 内存峰值叠加。
    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "mp4-sanitizer").apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())
    // 同一路径并发请求合并到同一个结果，避免重复读整文件。
    private val inflight = ConcurrentHashMap<String, MutableList<(String) -> Unit>>()
    // 已算过的路径直接返回缓存路径，不再每次读整文件。
    private val resolved = ConcurrentHashMap<String, String>()

    /**
     * 异步清洗：主线程只做尺寸预检与缓存命中判断，整文件读/改/写全部丢到单线程池，
     * 完成后回主线程回调 [onReady]。彻底移除旧的 `runBlocking(IO)`——那只是把磁盘 IO
     * 挪到别的线程，主线程仍然原地等它跑完，UI 一样卡死（数据大时甚至 ANR）。
     *
     * @param onReady 在主线程回调：可播放的路径（已清洗缓存或原路径）。
     */
    fun sanitizeAsync(context: Context, path: String, onReady: (String) -> Unit) {
        val source = File(path)
        if (!source.isFile) {
            main.post { onReady(path) }
            return
        }
        // 尺寸预检、缓存命中都在主线程快速判定，不读文件内容。
        if (source.length() > MAX_BYTES) {
            Log.w(TAG, "mp4 sanitize skipped: file too large path=$path size=${source.length()}")
            main.post { onReady(path) }
            return
        }
        val cacheDir = File(context.cacheDir, "drama-play").apply { mkdirs() }
        val cache = File(cacheDir, "${source.name}-${source.length()}-${source.lastModified()}.mp4")
        if (cache.isFile && cache.length() > 0) {
            main.post { onReady(cache.absolutePath) }
            return
        }
        val key = source.absolutePath
        resolved[key]?.let { hit ->
            main.post { onReady(hit) }
            return
        }
        // 合并同一路径的在途请求。
        var queued = false
        val waiters = inflight.computeIfAbsent(key) { queued = true; mutableListOf() }
        synchronized(waiters) { waiters.add(onReady) }
        if (!queued) return
        io.execute {
            val result = try {
                val bytes = source.readBytes()
                val patched = patch(bytes)
                if (patched == 0) {
                    source.absolutePath
                } else {
                    FileOutputStream(cache).use { it.write(bytes) }
                    Log.i(TAG, "sanitized mp4 boxes=$patched source=${source.name} size=${bytes.size}")
                    cache.absolutePath
                }
            } catch (t: Throwable) {
                // 捕 Throwable 而非 Exception：OOM 也要兜底，退回原文件而不是崩进程。
                Log.w(TAG, "mp4 sanitize failed path=$path", t)
                source.absolutePath
            }
            resolved[key] = result
            val cbs = inflight.remove(key) ?: mutableListOf()
            val snapshot = synchronized(cbs) { cbs.toList() }
            main.post { snapshot.forEach { it(result) } }
        }
    }

    private fun patch(bytes: ByteArray): Int {
        var patches = 0
        fun u32(pos: Int): Long =
            ((bytes[pos].toLong() and 0xff) shl 24) or
                ((bytes[pos + 1].toLong() and 0xff) shl 16) or
                ((bytes[pos + 2].toLong() and 0xff) shl 8) or
                (bytes[pos + 3].toLong() and 0xff)

        fun writeU32(pos: Int, value: Int) {
            bytes[pos] = (value ushr 24).toByte()
            bytes[pos + 1] = (value ushr 16).toByte()
            bytes[pos + 2] = (value ushr 8).toByte()
            bytes[pos + 3] = value.toByte()
        }

        fun typeAt(pos: Int): String = String(bytes, pos, 4, Charsets.ISO_8859_1)

        fun walk(start: Int, end: Int) {
            var pos = start
            while (pos + 8 <= end) {
                val size32 = u32(pos)
                if (size32 < 8 || size32 > Int.MAX_VALUE) return
                val size = size32.toInt()
                if (pos + size > end) return
                when (typeAt(pos + 4)) {
                    "moov", "trak", "mdia", "minf", "stbl" -> walk(pos + 8, pos + size)
                    "stsd" -> {
                        if (pos + 16 > pos + size) return
                        val count = u32(pos + 12).toInt()
                        var entry = pos + 16
                        repeat(count) {
                            if (entry + 8 > pos + size) return@repeat
                            val entrySize = u32(entry).toInt()
                            if (entrySize < 8 || entry + entrySize > pos + size) return@repeat
                            val type = typeAt(entry + 4)
                            val header = when (type) {
                                "avc1", "hvc1", "hev1", "encv" -> 86
                                "mp4a", "enca" -> 36
                                else -> 0
                            }
                            if (header > 0 && entry + header <= entry + entrySize) {
                                var child = entry + header
                                var lastValid = child
                                while (child + 8 <= entry + entrySize) {
                                    val childSize = u32(child).toInt()
                                    if (childSize < 8 || child + childSize > entry + entrySize) break
                                    lastValid = child + childSize
                                    child += childSize
                                }
                                if (lastValid < entry + entrySize) {
                                    writeU32(entry, lastValid - entry)
                                    patches++
                                }
                            }
                            entry += entrySize
                        }
                    }
                }
                pos += size
            }
        }

        walk(0, bytes.size)
        return patches
    }
}
