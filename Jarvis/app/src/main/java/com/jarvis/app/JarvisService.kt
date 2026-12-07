package com.jarvis.app

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.*
import android.provider.AlarmClock
import android.speech.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class JarvisService : Service(), TextToSpeech.OnInitListener {
    private lateinit var sr: SpeechRecognizer
    private lateinit var tts: TextToSpeech
    private val h = Handler(Looper.getMainLooper())
    private var awake = false; private var speaking = false; private var running = false
    private val hist = JSONArray()
    companion object { var log: ((String) -> Unit)? = null; var inst: JarvisService? = null }
    private fun L(s: String) { h.post { log?.invoke(s) } }
    fun test(t: String) { h.post { awake = true; handle(t) } }
    private val wake = Regex("jarvis|jervis|jarbis|জার্ভিস|জারভিস|জার্বিস")
    private val SYS = "You are JARVIS, a voice assistant controlling the user's Android phone. Reply in the user's language, 1-3 short spoken sentences, no markdown. " +
        "If the user wants a phone action, reply with ONLY one line: ACT:<action>|<arg>. Actions: open|<app name>, call|<digits>, flash|on or off, back, home, " +
        "tap|<visible text>, type|<text>, timer|<minutes>, volume|up or down. Never do payments or deletions without the user confirming first."

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == "STOP") { stopSelf(); return START_NOT_STICKY }
        if (running) return START_STICKY
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("j", "Jarvis", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, JarvisService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "j").setContentTitle("Jarvis shunche").setContentText("\"Jarvis\" bole dako")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_delete), "Stop", stop).build()).build()
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        running = true; inst = this; L("Jarvis chalu holo")
        if (!SpeechRecognizer.isRecognitionAvailable(this)) L("!! Voice engine nei. Play Store theke Google ar Speech Services install/update koro")
        tts = TextToSpeech(this, this)
        sr = SpeechRecognizer.createSpeechRecognizer(this)
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() { L("kotha shunchi...") }
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(p: Bundle?) {}
            override fun onEvent(t: Int, p: Bundle?) {}
            override fun onError(e: Int) {
                if (e != 6 && e != 7) L("error $e: " + when (e) { 9 -> "mic permission nei"; 12, 13 -> "ei bhashar voice pack nei (Bhasha toggle koro)"; 1, 2, 4 -> "network/server somossa"; 5 -> "client error (voice engine nei?)"; 8 -> "recognizer busy"; else -> "onno error" })
                if (e == 8) sr.cancel()
                h.postDelayed({ listen() }, if (e == 6 || e == 7) 300 else 2000)
            }
            override fun onResults(r: Bundle?) {
                val t = r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (t.isNullOrBlank()) listen() else { L("shunlam: $t"); handle(t) }
            }
        })
        listen()
        return START_STICKY
    }

    override fun onInit(s: Int) {
        if (s != TextToSpeech.SUCCESS) L("!! Voice (TTS) engine nei")
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(u: String?) {}
            override fun onDone(u: String?) { speaking = false; h.post { listen() } }
            override fun onError(u: String?) { speaking = false; h.post { listen() } }
        })
    }

    private fun online(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java)
        return cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    private fun listen() {
        if (!running || speaking) return
        val lang = getSharedPreferences("j", 0).getString("lang", "en-US")
        try {
            sr.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang))
        } catch (e: Exception) { h.postDelayed({ listen() }, 1500) }
    }

    private fun say(t: String) {
        L("Jarvis: $t"); speaking = true; sr.cancel()
        tts.language = if (Regex("[\u0980-\u09FF]").containsMatchIn(t)) Locale("bn", "BD") else Locale.US
        tts.speak(t, TextToSpeech.QUEUE_FLUSH, null, "u")
    }

    private fun handle(text: String) {
        var cmd = text.lowercase()
        if (wake.containsMatchIn(cmd)) {
            cmd = cmd.replace(wake, "").trim()
            if (cmd.isEmpty()) { awake = true; say("Ji, bolun"); return }
        } else if (!awake) { listen(); return }
        awake = false
        val local = offline(cmd)
        if (local != null) { say(execute(local)); return }
        if (!online()) { say("Internet nei, eta ekhon offline pari na"); return }
        Thread {
            val key = getSharedPreferences("j", 0).getString("key", "") ?: ""
            val r = try { if (key.isBlank()) "Smart uttor-er jonno API key lagbe. Ekhon shudhu phone command pari." else if (key.startsWith("sk-ant")) claude(cmd) else gemini(cmd, key) } catch (e: Exception) { "AI-er sathe connect hocche na. API key ba internet check koro." }
            h.post { if (r.startsWith("ACT:")) say(execute(r.drop(4).trim())) else say(r) }
        }.start()
    }

    private fun offline(c: String): String? {
        val num = Regex("\\d+").find(c)?.value
        return when {
            Regex("torch|flash|টর্চ").containsMatchIn(c) -> if (Regex("off|বন্ধ|band").containsMatchIn(c)) "flash|off" else "flash|on"
            Regex("^(go )?back|পিছনে").containsMatchIn(c) -> "back"
            Regex("^(go )?home|হোম").containsMatchIn(c) -> "home"
            c.startsWith("open ") -> "open|" + c.removePrefix("open ").trim()
            c.startsWith("call ") && num != null -> "call|" + c.filter { it.isDigit() }
            Regex("timer|টাইমার").containsMatchIn(c) && num != null -> "timer|$num"
            Regex("volume up|ভলিউম বাড়").containsMatchIn(c) -> "volume|up"
            Regex("volume down|ভলিউম কম").containsMatchIn(c) -> "volume|down"
            Regex("what.*time|সময়").containsMatchIn(c) -> "time"
            else -> null
        }
    }

    private fun go(i: Intent) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        (JarvisAccess.i ?: this).startActivity(i)
    }

    private fun execute(act: String): String {
        val p = act.split("|", limit = 2); val v = p.getOrElse(1) { "" }.trim()
        return try {
            when (p[0].trim()) {
                "flash" -> { val cm = getSystemService(CameraManager::class.java); cm.setTorchMode(cm.cameraIdList[0], v != "off"); "Thik ache" }
                "back" -> JarvisAccess.i?.let { it.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK); "Ok" } ?: "Accessibility on koro"
                "home" -> JarvisAccess.i?.let { it.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME); "Ok" } ?: "Accessibility on koro"
                "tap" -> JarvisAccess.i?.let { if (it.tap(v)) "Tap korlam" else "$v pelam na" } ?: "Accessibility on koro"
                "type" -> JarvisAccess.i?.let { if (it.type(v)) "Likhlam" else "Kothao likhar jayga nei" } ?: "Accessibility on koro"
                "open" -> {
                    val pm = packageManager
                    val a = pm.getInstalledApplications(0).firstOrNull { pm.getLaunchIntentForPackage(it.packageName) != null && pm.getApplicationLabel(it).toString().lowercase().contains(v.lowercase()) }
                    val li = a?.let { pm.getLaunchIntentForPackage(it.packageName) }
                    if (li != null) { go(li); "$v khulchi" } else "$v app pelam na"
                }
                "call" -> { go(Intent(Intent.ACTION_CALL, Uri.parse("tel:$v"))); "Call korchi" }
                "timer" -> { go(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, v.toInt() * 60).putExtra(AlarmClock.EXTRA_SKIP_UI, true)); "$v minute-er timer dilam" }
                "volume" -> { getSystemService(AudioManager::class.java).adjustStreamVolume(AudioManager.STREAM_MUSIC, if (v == "up") AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI); "Ok" }
                "time" -> java.text.SimpleDateFormat("h:mm a", Locale.US).format(java.util.Date())
                else -> "Eta bujhlam na"
            }
        } catch (e: Exception) { "Eta korte parlam na: ${e.message}" }
    }

    private val gh = JSONArray()
    private fun gemini(q: String, key: String): String {
        gh.put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", q))))
        try {
            val body = JSONObject().put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYS)))).put("contents", gh)
            val c = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-flash-latest:generateContent").openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15000; c.readTimeout = 30000
            c.setRequestProperty("x-goog-api-key", key)
            c.setRequestProperty("content-type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val r = (if (c.responseCode < 400) c.inputStream else c.errorStream).bufferedReader().readText()
            val t = JSONObject(r).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text").trim()
            gh.put(JSONObject().put("role", "model").put("parts", JSONArray().put(JSONObject().put("text", t))))
            while (gh.length() > 12) gh.remove(0)
            return t
        } catch (e: Exception) { gh.remove(gh.length() - 1); throw e }
    }

    private fun claude(q: String): String {
        hist.put(JSONObject().put("role", "user").put("content", q))
        try {
            val body = JSONObject().put("model", "claude-sonnet-5-5").put("max_tokens", 300).put("system", SYS).put("messages", hist)
            val c = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15000; c.readTimeout = 30000
            c.setRequestProperty("x-api-key", getSharedPreferences("j", 0).getString("key", ""))
            c.setRequestProperty("anthropic-version", "2023-06-01")
            c.setRequestProperty("content-type", "application/json")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val r = (if (c.responseCode < 400) c.inputStream else c.errorStream).bufferedReader().readText()
            val t = JSONObject(r).getJSONArray("content").getJSONObject(0).getString("text").trim()
            hist.put(JSONObject().put("role", "assistant").put("content", t))
            while (hist.length() > 12) hist.remove(0)
            return t
        } catch (e: Exception) { hist.remove(hist.length() - 1); throw e }
    }

    override fun onDestroy() {
        running = false; inst = null; L("Jarvis bondho")
        try { sr.destroy(); tts.shutdown() } catch (e: Exception) {}
        super.onDestroy()
    }
}
