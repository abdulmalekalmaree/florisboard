/*
 * «لوحتي» fork addition. FlorisBoard is licensed under the Apache License,
 * Version 2.0; see LICENSE and the About screen for attribution.
 *
 * 💬 AI chat inside the keyboard: while the panel is open, key presses are
 * captured into the chat draft (via the IME emit interceptor) instead of
 * going to the target field, exactly like the reference «لوحتي» app.
 * History is stored only on-device; messages go to Gemini with the user's
 * own key only when the user sends them.
 */

package dev.patrickgold.florisboard.lawhati

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.ime.keyboard3.ImeActions
import dev.patrickgold.florisboard.ime.keyboard3.LocalImeController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.k3lp.lib.text.K3Descriptor
import org.k3lp.lib.text.K3String

@Composable
internal fun ChatPanel(colors: LawhatiColors) {
    val prefs by FlorisPreferenceStore
    val context = LocalContext.current
    val imeController = LocalImeController.current
    val scope = rememberCoroutineScope()

    var history by remember { mutableStateOf(LawhatiChatStore.load(context)) }
    var draft by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    fun send() {
        val text = draft.trim()
        if (text.isEmpty() || busy) return
        if (!prefs.lawhati.aiDisclosureSeen.get()) {
            error = "اضغط «إرسال» للموافقة أولاً على إرسال رسائل الشات إلى Gemini"
            return
        }
        draft = ""
        error = null
        val newHistory = history + ("user" to text)
        history = newHistory
        LawhatiChatStore.save(context, newHistory)
        busy = true
        scope.launch {
            try {
                val reply = withContext(Dispatchers.IO) {
                    Gemini.chat(
                        dev.patrickgold.florisboard.lawhati.LawhatiKeyStore.decrypt(prefs.lawhati.geminiApiKey.get()),
                        prefs.lawhati.geminiModel.get(),
                        newHistory.takeLast(20),
                    )
                }
                history = newHistory + ("model" to reply)
                LawhatiChatStore.save(context, history)
            } catch (e: Gemini.Fail) {
                error = e.msgAr
            } catch (e: Exception) {
                error = "تعذّر إرسال الرسالة — حاول مجدداً"
            }
            busy = false
        }
    }

    // Capture typing into the chat draft while the panel is open (only when
    // a key is set; otherwise the panel just shows the setup notice and
    // typing must keep going to the target field).
    DisposableEffect(Unit) {
        if (dev.patrickgold.florisboard.lawhati.LawhatiKeyStore.decrypt(prefs.lawhati.geminiApiKey.get()).isBlank()) {
            return@DisposableEffect onDispose { }
        }
        imeController.setEmitInterceptor { value ->
            when (value) {
                is K3String -> draft += value.toText()
                is K3Descriptor -> when (value) {
                    ImeActions.Backspace -> {
                        if (draft.isNotEmpty()) {
                            val end = draft.offsetByCodePoints(draft.length, -1)
                            draft = draft.substring(0, end)
                        }
                    }
                    ImeActions.Enter -> send()
                    // Everything else (language switch, panels, settings…)
                    // keeps its normal behaviour.
                    else -> imeController.updateStateBlocking { emitDescriptor(value) }
                }
            }
        }
        onDispose { imeController.setEmitInterceptor(null) }
    }

    LaunchedEffect(history.size, busy) {
        if (history.isNotEmpty()) {
            listState.animateScrollToItem(history.size - 1)
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("💬 شات ذكاء", color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        LawhatiButton("جديد", colors) {
            history = emptyList()
            draft = ""
            error = null
            LawhatiChatStore.clear(context)
        }
        Spacer(Modifier.padding(horizontal = 4.dp))
        LawhatiButton("إغلاق ✕", colors) { LawhatiState.close() }
    }
    Spacer(Modifier.height(8.dp))

    if (KeyMissingNotice(colors)) return

    DisclosureGate(colors, "رسائلك في الشات") { guard ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (history.isEmpty()) {
                item {
                    Text(
                        "اسأل الذكاء أي شيء — اكتب باللوحة أسفل ثم «إرسال» أو Enter. " +
                            "يمكنك إدراج أي رد في الخانة أو نسخه.",
                        color = colors.muted, fontSize = 14.sp,
                    )
                }
            }
            itemsIndexed(history) { _, (role, text) ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = if (role == "user") Alignment.Start else Alignment.End,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.88f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (role == "user") colors.chip else colors.preview)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(text, color = colors.onSurface, fontSize = 15.sp)
                    }
                    if (role == "model") {
                        Spacer(Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LawhatiButton("إدراج في الخانة", colors) {
                                LawhatiTextOps.insertText(text)
                                LawhatiState.close()
                            }
                            LawhatiButton("نسخ", colors) {
                                copyToClipboard(context, text)
                            }
                        }
                    }
                }
            }
            if (busy) {
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator()
                        Text("جارٍ التفكير…", color = colors.muted, fontSize = 14.sp)
                    }
                }
            }
        }
        error?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = androidx.compose.ui.graphics.Color(0xFFB3261E), fontSize = 14.sp)
        }
        Spacer(Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.chip)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(
                    text = if (draft.isEmpty()) "اكتب رسالتك…" else draft,
                    color = if (draft.isEmpty()) colors.muted else colors.onSurface,
                    fontSize = 15.sp,
                )
            }
            LawhatiButton("إرسال", colors, primary = true, enabled = !busy && draft.isNotBlank()) {
                guard { send() }
            }
        }
    }
}
