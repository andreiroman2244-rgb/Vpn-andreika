package com.example.keyfinder

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.util.Base64
import android.widget.*
import org.json.JSONObject
import java.net.*
import java.util.concurrent.Executors

val SOURCES = listOf(
    "https://raw.githubusercontent.com/kasesm/Free-Config/refs/heads/main/vless_raw.txt",
    "https://raw.githubusercontent.com/kasesm/Free-Config/refs/heads/main/trojan_raw.txt",
    "https://raw.githubusercontent.com/kasesm/Free-Config/refs/heads/main/vmess_raw.txt",
    "https://raw.githubusercontent.com/ebrasha/free-v2ray-public-list/refs/heads/main/vless_configs.txt",
    "https://raw.githubusercontent.com/ebrasha/free-v2ray-public-list/refs/heads/main/trojan_configs.txt",
    "https://github.com/Epodonios/v2ray-configs/raw/main/Splitted-By-Protocol/vless.txt",
    "https://github.com/Epodonios/v2ray-configs/raw/main/Splitted-By-Protocol/trojan.txt",
)

data class Key(val uri: String, val host: String, val port: Int, var ping: Long = -1)

class MainActivity : Activity() {
    private val pool = Executors.newFixedThreadPool(24)
    private val keys = mutableListOf<Key>()
    private lateinit var adapter: ArrayAdapter<String>
    private lateinit var status: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 48, 24, 24) }
        val btn = Button(this).apply { text = "Найти ключи" }
        status = TextView(this)
        val list = ListView(this)
        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, mutableListOf())
        list.adapter = adapter
        root.addView(btn); root.addView(status); root.addView(list)
        setContentView(root)
        btn.setOnClickListener { search() }
        list.setOnItemClickListener { _, _, i, _ -> use(keys[i]) }
    }

    private fun search() {
        keys.clear(); adapter.clear()
        status.text = "Загрузка списков…"
        Thread {
            val found = SOURCES.flatMap { fetch(it) }.distinct().mapNotNull(::parse)
            runOnUiThread { status.text = "Найдено ${found.size}, проверяю…" }
            val latch = java.util.concurrent.CountDownLatch(found.size)
            found.forEach { k ->
                pool.execute {
                    k.ping = tcpPing(k.host, k.port)
                    latch.countDown()
                }
            }
            latch.await()
            val alive = found.filter { it.ping >= 0 }.sortedBy { it.ping }
            runOnUiThread {
                keys.addAll(alive)
                adapter.addAll(alive.map { "${it.ping} мс  ${it.uri.substringBefore("://")}  ${it.host}:${it.port}" })
                status.text = "Рабочих: ${alive.size} из ${found.size}. Нажми на ключ, чтобы использовать."
            }
        }.start()
    }

    private fun fetch(url: String): List<String> = try {
        val raw = URL(url).openConnection().apply { connectTimeout = 8000; readTimeout = 8000 }
            .getInputStream().bufferedReader().readText().trim()
        val text = if (raw.contains("://")) raw
        else String(Base64.decode(raw, Base64.DEFAULT or Base64.URL_SAFE))
        text.lines().map { it.trim() }.filter { l -> PROTOS.any { l.startsWith("$it://") } }
    } catch (e: Exception) { emptyList() }

    private fun parse(line: String): Key? = try {
        if (line.startsWith("vmess://")) {
            val j = JSONObject(String(Base64.decode(line.removePrefix("vmess://"), Base64.DEFAULT)))
            Key(line, j.getString("add"), j.get("port").toString().toInt())
        } else {
            val u = URI(line)
            if (u.host != null && u.port > 0) Key(line, u.host, u.port) else null
        }
    } catch (e: Exception) { null }

    private fun tcpPing(host: String, port: Int): Long = try {
        val t = System.currentTimeMillis()
        Socket().use { it.connect(InetSocketAddress(host, port), 2500) }
        System.currentTimeMillis() - t
    } catch (e: Exception) { -1 }

    private fun use(k: Key) {
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("key", k.uri))
        Toast.makeText(this, "Ключ скопирован", Toast.LENGTH_SHORT).show()
        packageManager.getLaunchIntentForPackage("com.v2ray.ang")?.let { startActivity(it) }
    }

    companion object { val PROTOS = listOf("vless", "vmess", "trojan", "ss") }
}
