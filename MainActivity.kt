package com.example.jarvis

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.telephony.SmsManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

private const val CLAUDE_API_KEY = "BU_YERGA_API_KALITINGIZ"
private const val MODEL = "claude-haiku-5-5"
private const val SPEECH_REQUEST = 1
private const val PERMISSION_REQUEST = 2

private val SYSTEM_PROMPT = """
Sen Jarvis'san, foydalanuvchining shaxsiy ovozli yordamchisisan.
Har doim o'zbek tilida qisqa javob ber.
Faqat quyidagi JSON formatida javob qaytar, boshqa hech narsa yozma, markdown ham ishlatma:
{"say": "ovozda aytiladigan javob", "action": {"type": "...", "params": {...}}}

Ruxsat etilgan action turlari:
- none: {}  (oddiy suhbat uchun)
- open_app: {"name": "ilova nomi"}  (masalan Telegram)
- set_alarm: {"hour": 0-23, "minute": 0-59, "message": "..."}
- set_timer: {"seconds": 60, "message": "..."}
- call: {"number": "+998..."}
- send_sms: {"number": "...", "text": "..."}
- wifi_settings: {}
- bluetooth_settings: {}
- search_web: {"query": "..."}

Muhim: agar foydalanuvchi telefon raqamini yoki vaqtni aniq aytmagan bo'lsa, action none bo'lsin va so'rab ol.
""".trimIndent()

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    private lateinit var tts: TextToSpeech
    private lateinit var output: TextView
    private val history = JSONArray()
    private var pendingAction: JSONObject? = null
    private val riskyActions = setOf("send_sms")
    private var ttsReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        output = TextView(this).apply {
            textSize = 18f
            setPadding(24, 24, 24, 24)
            text = "Salom! Tugmani bosib gapiring."
        }
        val scroll = ScrollView(this).apply { addView(output) }
        val button = Button(this).apply {
            text = "Gapirish"
            textSize = 20f
            setOnClickListener { listen() }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
            addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(button)
        })

        tts = TextToSpeech(this, this)
        requestPermissions(
            arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.SEND_SMS),
            PERMISSION_REQUEST
        )
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts.setLanguage(Locale("uz", "UZ"))
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts.setLanguage(Locale.US)
            }
            ttsReady = true
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSION_REQUEST && grantResults.any { it != PackageManager.PERMISSION_GRANTED }) {
            say("Ba'zi ruxsatlar berilmadi. Ovoz yoki SMS ishlamasligi mumkin.")
        }
    }

    private fun listen() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "uz-UZ")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Gapiring...")
        }
        try {
            startActivityForResult(intent, SPEECH_REQUEST)
        } catch (e: Exception) {
            say("Ovoz tanish bu telefonda ishlamaydi.")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != SPEECH_REQUEST || resultCode != RESULT_OK) return
        val heard = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return
        addLine("Siz: $heard")
        onSpeech(heard)
    }

    private fun onSpeech(text: String) {
        val pending = pendingAction
        if (pending != null) {
            pendingAction = null
            val answer = text.lowercase().filter { it.isLetter() }
            if (answer in setOf("ha", "xa", "yes", "ok")) {
                execute(pending)
            } else {
                say("Bekor qilindi.")
            }
            return
        }
        ask(text)
    }

    private fun ask(userText: String) {
        addLine("O'ylayapman...")
        Thread {
            try {
                val messages = JSONArray(history.toString())
                messages.put(JSONObject().put("role", "user").put("content", userText))

                val body = JSONObject()
                    .put("model", MODEL)
                    .put("max_tokens", 400)
                    .put("system", SYSTEM_PROMPT)
                    .put("messages", messages)

                val conn = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("x-api-key", CLAUDE_API_KEY)
                conn.setRequestProperty("anthropic-version", "2023-06-01")
                conn.outputStream.use { it.write(body.toString().toByteArray()) }

                val raw = conn.inputSt
