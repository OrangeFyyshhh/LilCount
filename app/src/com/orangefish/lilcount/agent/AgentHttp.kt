package com.orangefish.lilcount.agent

import java.io.BufferedReader
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/**
 * 网络层（spec-s2 §3 / §4 / §13）：`HttpURLConnection` + 手写 SSE，不引第三方库（split §7.1）。
 *
 * - 连接 15s；读超时由调用方给（`pref.agent.timeoutMs`）。
 * - 看门狗按**上次收到字节的时间戳**判超时：代理保持连接却不发数据时 `read` 不返回，
 *   光靠 `setReadTimeout` 不够（spec §4），所以另起一条守护线程 `disconnect()` 打断。
 * - 半开 / 代理截断由调用方看有没有结束标记（本类只如实报告 EOF）。
 */
internal class AgentHttp(private val userAgent: String) {

    /** 网络失败：`kind` 直接进 spec §6 的错误码（`E_NET` / `E_TIMEOUT`）。 */
    class NetFail(val kind: String, detail: String) : IOException(detail)

    /** 打开结果：状态码 + Content-Type + 可读流。 */
    private class LineError(val e: IOException)

    inner class Open internal constructor(
        val conn: HttpURLConnection,
        val code: Int,
        val contentType: String
    ) {
        internal var input: InputStream? = null
        @Volatile internal var lastByteAt: Long = System.currentTimeMillis()
        @Volatile internal var totalBytes: Long = 0
        @Volatile internal var closed = false
        @Volatile internal var timedOut = false

        private fun stream(): InputStream {
            input?.let { return it }
            val raw = if (code >= 400) conn.errorStream else conn.inputStream
            val s: InputStream = raw ?: throw NetFail("E_NET", "响应体为空（HTTP $code）")
            val tap = object : FilterInputStream(s) {
                override fun read(): Int {
                    val b = super.read()
                    if (b >= 0) { totalBytes++; lastByteAt = System.currentTimeMillis() }
                    return b
                }
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    val n = super.read(b, off, len)
                    if (n > 0) { totalBytes += n; lastByteAt = System.currentTimeMillis() }
                    return n
                }
            }
            input = tap
            return tap
        }

        /** 整段读（错误体 / 非流式 JSON），最多 [max] 字节。 */
        fun text(max: Int = 64 * 1024): String {
            val s = stream()
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (out.size() < max) {
                val n = s.read(buf, 0, minOf(buf.size, max - out.size()))
                if (n <= 0) break
                out.write(buf, 0, n)
            }
            return String(out.toByteArray(), Charsets.UTF_8)
        }

        /**
         * 逐行读（`\n` 切、行尾 `\r` 由 `readLine` 去掉），每行交给 [onLine]；
         * 返回是否因看门狗超时被打断。看门狗在 [readMs] 内没收到任何字节就 `disconnect()`。
         */
        fun lines(readMs: Int, onLine: (String) -> Unit): Boolean {
            val s = stream()
            lastByteAt = System.currentTimeMillis()
            val dog = startWatchdog(readMs)
            val eof = Any()
            val q = ArrayBlockingQueue<Any>(64)
            val reader = Thread({
                try {
                    val r = BufferedReader(InputStreamReader(s, Charsets.UTF_8), 8192)
                    while (!closed && !timedOut) {
                        val line = try {
                            r.readLine()
                        } catch (e: IOException) {
                            if (!timedOut && !closed) {
                                while (!closed && !q.offer(LineError(e), 100, TimeUnit.MILLISECONDS)) {}
                            }
                            break
                        } ?: break
                        while (!closed && !q.offer(line, 100, TimeUnit.MILLISECONDS)) {}
                    }
                } catch (_: Exception) {
                } finally {
                    while (!closed && !timedOut && !q.offer(eof, 100, TimeUnit.MILLISECONDS)) {}
                }
            }, "lilcount-http-read")
            reader.isDaemon = true
            reader.start()
            try {
                while (!closed && !timedOut) {
                    val item = try { q.poll(100, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) { null }
                    if (item == null) continue
                    if (item === eof) break
                    if (item is LineError) {
                        throw NetFail("E_NET", item.e.javaClass.simpleName + ": " + (item.e.message ?: ""))
                    }
                    onLine(item as String)
                }
            } finally {
                dog.interrupt()
            }
            return timedOut
        }

        private fun startWatchdog(readMs: Int): Thread {
            val t = Thread({
                while (!closed) {
                    try {
                        Thread.sleep(200)
                    } catch (_: InterruptedException) {
                        return@Thread
                    }
                    if (closed) return@Thread
                    if (System.currentTimeMillis() - lastByteAt > readMs) {
                        timedOut = true
                        try { conn.disconnect() } catch (_: Exception) {}
                        return@Thread
                    }
                }
            }, "lilcount-agent-watchdog")
            t.isDaemon = true
            t.start()
            return t
        }

        fun close() {
            if (closed) return
            closed = true
            val inRef = input
            /* 断开可能等读线程释放连接；异步入守护线程，cancel/停止不被网络阻塞。 */
            Thread({
                try { conn.disconnect() } catch (_: Exception) {}
                try { inRef?.close() } catch (_: Exception) {}
            }, "lilcount-http-close").apply { isDaemon = true }.start()
        }
    }

    /**
     * 打开连接。[body] 非空即 POST JSON。[timeoutMs] 同时作为 `setReadTimeout` 的兜底
     * （真判定仍靠看门狗，见 [Open.lines]）。
     */
    fun open(
        url: String,
        method: String,
        headers: Map<String, String>,
        body: String?,
        connectMs: Int = CONNECT_MS,
        timeoutMs: Int = 60_000
    ): Open {
        val conn = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            throw NetFail("E_NET", e.javaClass.simpleName + ": " + (e.message ?: url))
        }
        try {
            conn.requestMethod = method
            conn.connectTimeout = connectMs
            conn.readTimeout = timeoutMs
            conn.instanceFollowRedirects = true
            conn.useCaches = false
            conn.setRequestProperty("User-Agent", userAgent)
            for ((k, v) in headers) conn.setRequestProperty(k, v)
            if (body != null) {
                val bytes = body.toByteArray(Charsets.UTF_8)
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                val out: OutputStream = conn.outputStream
                out.write(bytes)
                out.flush()
                out.close()
            }
            val code = conn.responseCode
            return Open(conn, code, conn.contentType ?: "")
        } catch (e: NetFail) {
            try { conn.disconnect() } catch (_: Exception) {}
            throw e
        } catch (e: java.net.SocketTimeoutException) {
            try { conn.disconnect() } catch (_: Exception) {}
            throw NetFail("E_TIMEOUT", "连接超时")
        } catch (e: Exception) {
            try { conn.disconnect() } catch (_: Exception) {}
            throw NetFail("E_NET", e.javaClass.simpleName + ": " + (e.message ?: ""))
        }
    }

    /** spec §6 `http get`：只允许 http/https，重定向 ≤ 3 跳，15s 超时，body ≤ 64 KB。 */
    fun getFollow(url: String, maxBytes: Int = 64 * 1024): String {
        var target = url
        var hop = 0
        while (true) {
            val low = target.lowercase()
            if (!low.startsWith("http://") && !low.startsWith("https://")) {
                throw NetFail("E_NET", "只允许 http/https")
            }
            val o = open(target, "GET", mapOf("Accept" to "*/*"), null, 15_000, 15_000)
            try {
                if (o.code in 300..399) {
                    val loc = o.conn.getHeaderField("Location")
                    if (loc.isNullOrBlank()) throw NetFail("E_NET", "重定向缺 Location（HTTP ${o.code}）")
                    if (++hop > 3) throw NetFail("E_NET", "重定向超过 3 跳")
                    target = URL(URL(target), loc).toString()
                    continue
                }
                val body = o.text(maxBytes)
                return JSONObject()
                    .put("status", o.code)
                    .put("body", body)
                    .put("truncated", o.totalBytes > maxBytes)
                    .toString()
            } finally {
                o.close()
            }
        }
    }

    /**
     * spec §7.3 的 embedder：OpenAI 兼容 `/embeddings`，一次一批。
     * 失败 / 未配置一律返回 null（`LibraryStore` 据此回退，不抛到界面）。
     */
    fun embed(url: String, key: String, model: String, texts: List<String>): List<FloatArray>? {
        if (url.isBlank() || model.isBlank() || texts.isEmpty()) return null
        val payload = JSONObject()
            .put("model", model)
            .put("input", JSONArray(texts))
        val headers = HashMap<String, String>()
        headers["Accept"] = "application/json"
        if (key.isNotBlank()) headers["Authorization"] = "Bearer $key"
        val o = try {
            open(joinPath(url, "/embeddings"), "POST", headers, payload.toString(), 15_000, 60_000)
        } catch (e: Exception) {
            return null
        }
        try {
            val body = o.text(4 * 1024 * 1024)
            if (o.code >= 400) return null
            val arr = JSONObject(body).optJSONArray("data") ?: return null
            val out = ArrayList<FloatArray>(arr.length())
            for (i in 0 until arr.length()) {
                val e = arr.optJSONObject(i)?.optJSONArray("embedding") ?: return null
                val f = FloatArray(e.length())
                for (j in 0 until e.length()) f[j] = e.optDouble(j, 0.0).toFloat()
                out.add(f)
            }
            return if (out.size == texts.size) out else null
        } catch (e: Exception) {
            return null
        } finally {
            o.close()
        }
    }

    companion object {
        const val CONNECT_MS = 15_000

        /** baseUrl 去掉尾部 `/` 再拼固定后缀；已以该后缀结尾则原样用（spec §3 路径拼接）。 */
        fun joinPath(baseUrl: String, suffix: String): String {
            val b = baseUrl.trim().trimEnd('/')
            if (b.isEmpty()) return suffix
            return if (b.endsWith(suffix)) b else b + suffix
        }

        /** 局域网明文只在用户显式开启时放行，且只对 RFC1918 / 127.0.0.1 / localhost（spec §3）。 */
        fun isLanHost(host: String): Boolean {
            val h = host.lowercase()
            if (h == "localhost" || h == "127.0.0.1" || h == "::1") return true
            val p = h.split('.')
            if (p.size != 4) return false
            val n = p.map { it.toIntOrNull() ?: return false }
            if (n.any { it < 0 || it > 255 }) return false
            return n[0] == 10 ||
                (n[0] == 172 && n[1] in 16..31) ||
                (n[0] == 192 && n[1] == 168)
        }
    }
}
