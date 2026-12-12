package dev.patrickgold.florisboard.lawhati

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/** Optional AI translation + voice transcription via the user's own Gemini
 *  API key. Called ONLY when the user explicitly requests a translation or
 *  records a voice note and stops it. The key is never logged and never
 *  sent anywhere except Google's endpoint. */
object Gemini {
    class Fail(val msgAr: String) : Exception(msgAr)

    @Volatile private var activeConn: HttpURLConnection? = null

    /** Cancel the in-flight request, if any (panel closed / new request). */
    fun cancelActive() {
        try { activeConn?.disconnect() } catch (e: Exception) { /* ignore */ }
        activeConn = null
    }

    fun translate(apiKey: String, model: String, text: String, fromLang: String, toLang: String): String {
        if (apiKey.isBlank()) throw Fail("لا يوجد مفتاح Gemini — أدخله من إعدادات لوحتي")
        val fromName = langName(fromLang); val toName = langName(toLang)
        val prompt = "Translate the following text from $fromName to $toName. " +
            "Reply with the translation only, no explanation, no quotes. Keep the tone natural and preserve line breaks and punctuation style.\n\n$text"
        return generate(apiKey, model, prompt)
    }

    fun testKey(apiKey: String, model: String): String = generate(apiKey, model, "Reply with exactly: OK")

    /** Writing assistant (Phase 3): rewrite [text] in the same language.
     *  mode: polish / grammar / formal / friendly. Meaning, names and
     *  numbers preserved; reply is the rewritten text only. */
    fun rewrite(apiKey: String, model: String, text: String, mode: String): String {
        if (apiKey.isBlank()) throw Fail("لا يوجد مفتاح Gemini — أدخله من إعدادات لوحتي")
        val instruction = when (mode) {
            "grammar" -> "Correct only spelling, grammar and punctuation errors. " +
                "Change as little as possible; keep the wording, dialect and tone as they are."
            "formal" -> "Rewrite it in a polite, formal, professional tone, suitable for work or official messages."
            "friendly" -> "Rewrite it in a warm, friendly, natural tone, as one would write to a friend."
            else -> "Rewrite it in a polished, clear, natural way, improving phrasing and flow."
        }
        val prompt = "You are a writing assistant. $instruction " +
            "Keep the SAME language as the text (Arabic stays Arabic, Turkish stays Turkish, English stays English). " +
            "Preserve the exact meaning, names, numbers and facts; do not add new information. " +
            "Reply with the rewritten text only, no explanation, no quotes.\n\n$text"
        return generate(apiKey, model, prompt, temperature = if (mode == "grammar") 0.2 else 0.7)
    }

    /** Transcribe recorded audio (WAV bytes). If [translateTo] is set, the
     *  same call transcribes AND translates, returning only the translation. */
    fun transcribe(apiKey: String, model: String, audio: ByteArray, mime: String,
                   translateTo: String?): String {
        if (apiKey.isBlank()) throw Fail("لا يوجد مفتاح Gemini — أدخله من إعدادات لوحتي")
        if (audio.isEmpty()) throw Fail("التسجيل فارغ — حاول مجدداً")
        val prompt = if (translateTo == null) {
            "Transcribe this audio exactly as spoken, in the language spoken " +
            "(Arabic, Turkish, or English). Add natural punctuation. " +
            "Reply with the transcription only, no explanation, no quotes. " +
            "If there is no intelligible speech, reply with exactly: [لا كلام]"
        } else {
            "Transcribe this audio and translate it into ${langName(translateTo)}. " +
            "The speaker most likely speaks Arabic, Turkish, or English. " +
            "Reply with the ${langName(translateTo)} translation only, natural tone, " +
            "no explanation, no quotes, no transcription. " +
            "If there is no intelligible speech, reply with exactly: [لا كلام]"
        }
        val b64 = android.util.Base64.encodeToString(audio, android.util.Base64.NO_WRAP)
        val out = generate(apiKey, model, prompt, b64, mime, readTimeoutMs = 60000)
        if (out.contains("[لا كلام]")) throw Fail("لم يُسمع كلام واضح — قرّب الهاتف وحاول مجدداً")
        return out
    }

    /** Multi-turn AI chat (v2.1). [history] is oldest→newest (role, text)
     *  with role "user"/"model", already trimmed by the caller to the last
     *  ~20 turns. Answers in the user's language, concise. */
    fun chat(apiKey: String, model: String, history: List<Pair<String, String>>): String {
        if (apiKey.isBlank()) throw Fail("لا يوجد مفتاح Gemini — أدخله من إعدادات لوحتي")
        if (history.isEmpty()) throw Fail("اكتب رسالة أولاً")
        // Gemini multi-turn expects alternating roles starting with user:
        // drop any leading model turns and merge consecutive same-role
        // messages (e.g. a user message whose reply failed).
        val merged = ArrayList<Pair<String, String>>()
        for ((role, text) in history) {
            val r = if (role == "model") "model" else "user"
            if (merged.isEmpty() && r == "model") continue
            if (merged.isNotEmpty() && merged.last().first == r)
                merged[merged.lastIndex] = r to (merged.last().second + "\n" + text)
            else merged.add(r to text)
        }
        if (merged.isEmpty()) throw Fail("اكتب رسالة أولاً")
        val contents = JSONArray()
        for ((role, text) in merged) {
            contents.put(JSONObject().apply {
                put("role", if (role == "model") "model" else "user")
                put("parts", JSONArray().put(JSONObject().apply { put("text", text) }))
            })
        }
        val body = JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().apply {
                    put("text", "You are a helpful assistant inside the user's keyboard. " +
                        "Answer in the same language the user writes in (Arabic, Turkish, or English). " +
                        "Be concise and direct; the chat window is small. Use plain text with simple " +
                        "line breaks; avoid heavy markdown, tables, and long lists unless asked.")
                }))
            })
            put("contents", contents)
            put("generationConfig", JSONObject().apply { put("temperature", 0.7) })
        }
        return postGenerate(apiKey, model, body, readTimeoutMs = 60000)
    }

    private fun langName(code: String) = when (code) {
        "ar" -> "Arabic"; "tr" -> "Turkish"; "en" -> "English"; else -> code
    }

    private fun generate(apiKey: String, model: String, prompt: String,
                         audioBase64: String? = null, audioMime: String? = null,
                         readTimeoutMs: Int = 30000, temperature: Double = 0.2): String {
        val reqParts = JSONArray().put(JSONObject().apply { put("text", prompt) })
        if (audioBase64 != null && audioMime != null) {
            reqParts.put(JSONObject().apply {
                put("inline_data", JSONObject().apply {
                    put("mime_type", audioMime); put("data", audioBase64)
                })
            })
        }
        val body = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().apply { put("parts", reqParts) }))
            put("generationConfig", JSONObject().apply { put("temperature", temperature) })
        }
        return postGenerate(apiKey, model, body, readTimeoutMs)
    }

    private fun postGenerate(apiKey: String, model: String, body: JSONObject,
                             readTimeoutMs: Int): String {
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/${model.trim()}:generateContent")
        var conn: HttpURLConnection? = null
        try {
            cancelActive()
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000; readTimeout = readTimeoutMs
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("x-goog-api-key", apiKey.trim())
            }
            activeConn = conn
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resp = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).readText()
            if (code !in 200..299) throw Fail(errorAr(code, resp))
            val json = JSONObject(resp)
            val parts = json.optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts")
            val sb = StringBuilder()
            if (parts != null) for (i in 0 until parts.length()) sb.append(parts.optJSONObject(i)?.optString("text") ?: "")
            val out = sb.toString().trim()
            if (out.isEmpty()) throw Fail("رد فارغ من Gemini — حاول مجدداً")
            return out
        } catch (e: Fail) { throw e
        } catch (e: java.net.SocketTimeoutException) {
            throw Fail("انتهت مهلة الاتصال — الشبكة بطيئة، حاول مجدداً")
        } catch (e: java.net.UnknownHostException) {
            throw Fail("لا يوجد اتصال بالإنترنت — تحقق من الشبكة وحاول مجدداً")
        } catch (e: Exception) {
            throw Fail("تعذّر الاتصال — تحقق من الإنترنت وحاول مجدداً")
        } finally {
            if (activeConn === conn) activeConn = null
            conn?.disconnect()
        }
    }

    private fun errorAr(code: Int, body: String): String {
        val lower = body.lowercase()
        return when {
            code == 400 && (lower.contains("api key") || lower.contains("api_key")) -> "المفتاح غير صحيح — تحقق منه في الإعدادات"
            code == 401 || code == 403 -> "المفتاح مرفوض — تحقق منه أو أنشئ مفتاحاً جديداً"
            code == 404 -> "اسم النموذج غير موجود أو أُوقف — اختر نموذجاً آخر من إعدادات لوحتي (جرّب gemini-3.8-flash)"
            code == 429 -> "تجاوزت حد الاستخدام المجاني مؤقتاً — انتظر قليلاً"
            code >= 500 -> "خادم Gemini مشغول — حاول بعد قليل"
            else -> "خطأ من Gemini ($code) — حاول مجدداً"
        }
    }
}
