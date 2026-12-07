package com.jarvis.app

import android.Manifest.permission.*
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.*

class MainActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = getSharedPreferences("j", MODE_PRIVATE)
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 100, 40, 40) }
        val key = EditText(this).apply { hint = "Gemini API key (free) - khali rakhle offline mode"; setText(p.getString("key", "")) }
        fun btn(t: String, f: () -> Unit) = l.addView(Button(this).apply { text = t; setOnClickListener { f() } })
        l.addView(TextView(this).apply { text = "JARVIS"; textSize = 30f })
        l.addView(key)
        btn("1. Start Jarvis") {
            p.edit().putString("key", key.text.toString().trim()).apply()
            requestPermissions(arrayOf(RECORD_AUDIO, CALL_PHONE, POST_NOTIFICATIONS), 1)
        }
        btn("2. Accessibility on koro (tap/type/back/home)") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        btn("3. Overlay permission dao (background-e app khola)") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        btn("4. Battery: Unrestricted koro") { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        btn("Bhasha: English / Bangla toggle") {
            val n = if (p.getString("lang", "en-US") == "en-US") "bn-BD" else "en-US"
            p.edit().putString("lang", n).apply(); Toast.makeText(this, "Language: $n (Jarvis restart koro)", Toast.LENGTH_LONG).show()
        }
        btn("Stop Jarvis") { startService(Intent(this, JarvisService::class.java).setAction("STOP")) }
        val logv = TextView(this).apply { textSize = 13f; text = "Log:" }
        val lines = ArrayDeque<String>()
        JarvisService.log = { s -> lines.addLast(s); if (lines.size > 12) lines.removeFirst(); logv.text = "Log:\n" + lines.joinToString("\n") }
        val test = EditText(this).apply { hint = "Mic chara test: likho (jemon open whatsapp)" }
        l.addView(test)
        btn("Test command pathao") { JarvisService.inst?.test(test.text.toString()) ?: Toast.makeText(this, "Age Start Jarvis chaapo", Toast.LENGTH_SHORT).show() }
        l.addView(logv)
        setContentView(ScrollView(this).apply { addView(l) })
    }

    override fun onRequestPermissionsResult(c: Int, perms: Array<out String>, r: IntArray) {
        if (checkSelfPermission(RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            startForegroundService(Intent(this, JarvisService::class.java))
        else Toast.makeText(this, "Mic permission lagbe", Toast.LENGTH_LONG).show()
    }
}
