/*
 * «لوحتي» fork addition. FlorisBoard is licensed under the Apache License,
 * Version 2.0; see LICENSE and the About screen for attribution.
 */

package dev.patrickgold.florisboard.lawhati

import android.content.Context
import android.view.inputmethod.InputConnection
import dev.patrickgold.florisboard.FlorisImeService
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** Which «لوحتي» AI panel is open above the keyboard, if any. */
enum class LawhatiPanel {
    TRANSLATE, CHAT, IMPROVE, CORRECT, VOICE, LANGUAGE
}

object LawhatiState {
    val panel = MutableStateFlow<LawhatiPanel?>(null)

    /** True when the CORRECT panel was opened automatically after a finished
     *  sentence (🪄 mode on), so it should run immediately. */
    val correctAutoRun = MutableStateFlow(false)

    fun open(panel: LawhatiPanel) {
        correctAutoRun.value = false
        this.panel.value = panel
    }

    fun openAutoCorrect() {
        if (panel.value != null) return
        correctAutoRun.value = true
        panel.value = LawhatiPanel.CORRECT
    }

    fun close() {
        panel.value = null
        correctAutoRun.value = false
    }

    fun toggle(panel: LawhatiPanel) {
        if (this.panel.value == panel) close() else open(panel)
    }
}

/** Text capture/replacement against the target app's input field, mirroring
 *  the reference «لوحتي» behaviour: selection wins, otherwise the last
 *  sentence before the cursor; replacement only ever happens after the user
 *  confirms a preview. */
object LawhatiTextOps {
    class Source(val text: String, val replaceSelection: Boolean)

    fun inputConnection(): InputConnection? = FlorisImeService.currentInputConnection()

    fun lastSentence(ic: InputConnection): String {
        val before = ic.getTextBeforeCursor(2000, 0)?.toString() ?: return ""
        val trimmed = before.trimEnd()
        if (trimmed.isEmpty()) return ""
        val boundary = maxOf(
            trimmed.lastIndexOf('\n'),
            trimmed.dropLast(1).lastIndexOfAny(charArrayOf('.', '؟', '!', '?', '۔')),
        )
        return trimmed.substring(boundary + 1).trim()
    }

    /** Selection if any, else last sentence. Null if there is no text. */
    fun captureSentence(): Source? {
        val ic = inputConnection() ?: return null
        val selected = ic.getSelectedText(0)?.toString()
        if (!selected.isNullOrBlank()) return Source(selected.trim(), replaceSelection = true)
        val sentence = lastSentence(ic)
        return if (sentence.isEmpty()) null else Source(sentence, replaceSelection = false)
    }

    class Message(val text: String, val replaceSelection: Boolean, val beforeLen: Int, val afterLen: Int)

    /** Selection if any, else the whole field content around the cursor. */
    fun captureMessage(): Message? {
        val ic = inputConnection() ?: return null
        val selected = ic.getSelectedText(0)?.toString()
        if (!selected.isNullOrBlank()) {
            return Message(selected.trim(), replaceSelection = true, beforeLen = 0, afterLen = 0)
        }
        val before = ic.getTextBeforeCursor(4000, 0)?.toString() ?: ""
        val after = ic.getTextAfterCursor(4000, 0)?.toString() ?: ""
        val text = (before + after).trim()
        return if (text.isEmpty()) null
        else Message(text, replaceSelection = false, beforeLen = before.length, afterLen = after.length)
    }

    fun replaceSentence(source: Source, newText: String) {
        val ic = inputConnection() ?: return
        ic.finishComposingText()
        if (!source.replaceSelection) {
            val before = ic.getTextBeforeCursor(2000, 0)?.toString() ?: ""
            val idx = before.lastIndexOf(source.text)
            if (idx >= 0) ic.deleteSurroundingText(before.length - idx, 0)
            else ic.deleteSurroundingText(source.text.length, 0)
        }
        ic.commitText(newText, 1)
    }

    fun replaceMessage(message: Message, newText: String) {
        val ic = inputConnection() ?: return
        ic.finishComposingText()
        if (!message.replaceSelection) {
            ic.deleteSurroundingText(message.beforeLen, message.afterLen)
        }
        ic.commitText(newText, 1)
    }

    fun insertText(text: String) {
        val ic = inputConnection() ?: return
        ic.finishComposingText()
        val before = ic.getTextBeforeCursor(1, 0)?.toString() ?: ""
        val prefix = if (before.isNotEmpty() && before[0].isLetterOrDigit()) " " else ""
        ic.commitText(prefix + text, 1)
    }
}

/** AI chat history, stored only on-device (app-private SharedPreferences). */
object LawhatiChatStore {
    private const val PREFS = "lawhati_chat"
    private const val KEY = "history"
    private const val MAX = 200

    fun load(context: Context): List<Pair<String, String>> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    add(item.optString("role") to item.optString("text"))
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(context: Context, history: List<Pair<String, String>>) {
        val array = JSONArray()
        for ((role, text) in history.takeLast(MAX)) {
            array.put(JSONObject().apply {
                put("role", role)
                put("text", text)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, array.toString()).apply()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY).apply()
    }
}
