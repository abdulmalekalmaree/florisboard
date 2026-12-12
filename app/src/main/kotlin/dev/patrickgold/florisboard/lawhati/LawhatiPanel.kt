/*
 * «لوحتي» fork addition. FlorisBoard is licensed under the Apache License,
 * Version 2.0; see LICENSE and the About screen for attribution.
 *
 * AI panels shown above the keyboard. Every action that sends text/audio to
 * Gemini is explicitly user-triggered, uses the user's own key, and shows a
 * preview before anything in the target field is replaced.
 */

package dev.patrickgold.florisboard.lawhati

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import dev.patrickgold.florisboard.FlorisImeService
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.jetpref.datastore.model.collectAsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal class LawhatiColors(dark: Boolean) {
    val surface = if (dark) Color(0xFF202124) else Color(0xFFF7F3EA)
    val onSurface = if (dark) Color(0xFFE8EAED) else Color(0xFF1F1F1F)
    val muted = if (dark) Color(0xFF9AA0A6) else Color(0xFF5F6368)
    val accent = Color(0xFF0F766E)
    val onAccent = Color.White
    val chip = if (dark) Color(0xFF303134) else Color(0xFFE7DFCE)
    val preview = if (dark) Color(0xFF173B37) else Color(0xFFDFF2EE)
}

@Composable
internal fun lawhatiColors(): LawhatiColors = LawhatiColors(isSystemInDarkTheme())

@Composable
internal fun LawhatiButton(
    text: String,
    colors: LawhatiColors,
    primary: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    !enabled -> colors.chip
                    primary -> colors.accent
                    else -> colors.chip
                }
            )
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (primary && enabled) colors.onAccent else colors.onSurface,
            fontSize = 15.sp,
            fontWeight = if (primary) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

@Composable
internal fun LawhatiChip(
    text: String,
    selected: Boolean,
    colors: LawhatiColors,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50.dp))
            .background(if (selected) colors.accent else colors.chip)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(
            text = text,
            color = if (selected) colors.onAccent else colors.onSurface,
            fontSize = 14.sp,
        )
    }
}

@Composable
fun LawhatiPanelHost() {
    val panel by LawhatiState.panel.collectAsState()
    DisposableEffect(panel) {
        onDispose { Gemini.cancelActive() }
    }
    val current = panel ?: return
    val colors = lawhatiColors()
    androidx.compose.runtime.CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Rtl,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            when (current) {
                LawhatiPanel.TRANSLATE -> TranslatePanel(colors)
                LawhatiPanel.CHAT -> ChatPanel(colors)
                LawhatiPanel.IMPROVE -> ImprovePanel(colors)
                LawhatiPanel.CORRECT -> CorrectPanel(colors)
                LawhatiPanel.VOICE -> VoicePanel(colors)
                LawhatiPanel.LANGUAGE -> LanguagePanel(colors)
            }
        }
    }
}

@Composable
internal fun PanelHeader(title: String, colors: LawhatiColors) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        LawhatiButton("إغلاق ✕", colors) { LawhatiState.close() }
    }
    Spacer(Modifier.height(8.dp))
}

/** Returns true if an API key is set; otherwise shows the guidance row. */
@Composable
internal fun KeyMissingNotice(colors: LawhatiColors): Boolean {
    val prefs by FlorisPreferenceStore
    val key by prefs.lawhati.geminiApiKey.collectAsState()
    if (key.isNotBlank()) return false
    Text(
        "أدخل مفتاح Gemini أولاً من إعدادات «لوحتي — الذكاء».",
        color = colors.onSurface, fontSize = 15.sp,
    )
    Spacer(Modifier.height(8.dp))
    LawhatiButton("فتح الإعدادات", colors, primary = true) {
        LawhatiState.close()
        FlorisImeService.launchSettings()
    }
    return true
}

/**
 * One-time disclosure gate: [content] receives a `guard` function; wrap the
 * first AI call in it. Until the user accepts, an inline confirm is shown
 * instead of sending anything.
 */
@Composable
internal fun DisclosureGate(
    colors: LawhatiColors,
    what: String,
    content: @Composable (guard: (() -> Unit) -> Unit) -> Unit,
) {
    val prefs by FlorisPreferenceStore
    val seen by prefs.lawhati.aiDisclosureSeen.collectAsState()
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    if (!seen && pending != null) {
        Text(
            "سيُرسل $what إلى Gemini بمفتاحك الخاص لتنفيذ طلبك فقط، ولا يُحفظ عندنا. متابعة؟",
            color = colors.onSurface, fontSize = 15.sp,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LawhatiButton("موافق", colors, primary = true) {
                val action = pending
                pending = null
                scope.launch {
                    prefs.lawhati.aiDisclosureSeen.set(true)
                    action?.invoke()
                }
            }
            LawhatiButton("إلغاء", colors) { pending = null }
        }
        return
    }
    content { action -> if (seen) action() else pending = action }
}

@Composable
internal fun PreviewBox(text: String, colors: LawhatiColors) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.preview)
            .padding(12.dp),
    ) {
        Text(
            text = text,
            color = colors.onSurface,
            fontSize = 16.sp,
            modifier = Modifier
                .heightIn(max = 110.dp)
                .verticalScroll(rememberScrollState()),
        )
    }
}

internal fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText("lawhati", text))
}

// ---------------------------------------------------------------- translate

@Composable
private fun TranslatePanel(colors: LawhatiColors) {
    PanelHeader("🌍 ترجمة عربي ⇄ تركي", colors)
    if (KeyMissingNotice(colors)) return
    val prefs by FlorisPreferenceStore
    val scope = rememberCoroutineScope()
    val from by prefs.lawhati.translateFrom.collectAsState()
    val to by prefs.lawhati.translateTo.collectAsState()
    var source by remember { mutableStateOf(LawhatiTextOps.captureSentence()) }
    var preview by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    DisclosureGate(colors, "النص") { guard ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LawhatiChip("عربي ← تركي", from == "ar", colors) {
                scope.launch {
                    prefs.lawhati.translateFrom.set("ar")
                    prefs.lawhati.translateTo.set("tr")
                }
                preview = null
            }
            LawhatiChip("تركي ← عربي", from == "tr", colors) {
                scope.launch {
                    prefs.lawhati.translateFrom.set("tr")
                    prefs.lawhati.translateTo.set("ar")
                }
                preview = null
            }
            Spacer(Modifier.weight(1f))
            LawhatiButton("تحديث النص", colors) {
                source = LawhatiTextOps.captureSentence()
                preview = null
                error = null
            }
        }
        Spacer(Modifier.height(8.dp))
        val src = source
        if (src == null) {
            Text(
                "اكتب جملة في الخانة (أو حدّد نصاً) ثم اضغط «تحديث النص».",
                color = colors.muted, fontSize = 15.sp,
            )
        } else {
            Text(
                src.text,
                color = colors.onSurface, fontSize = 15.sp,
                modifier = Modifier
                    .heightIn(max = 64.dp)
                    .verticalScroll(rememberScrollState()),
            )
            Spacer(Modifier.height(8.dp))
            if (preview == null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LawhatiButton("ترجم", colors, primary = true, enabled = !busy) {
                        guard {
                            busy = true
                            error = null
                            scope.launch {
                                try {
                                    preview = withContext(Dispatchers.IO) {
                                        Gemini.translate(
                                            dev.patrickgold.florisboard.lawhati.LawhatiKeyStore.decrypt(prefs.lawhati.geminiApiKey.get()),
                                            prefs.lawhati.geminiModel.get(),
                                            src.text, from, to,
                                        )
                                    }
                                } catch (e: Gemini.Fail) {
                                    error = e.msgAr
                                } catch (e: Exception) {
                                    error = "تعذّرت الترجمة — حاول مجدداً"
                                }
                                busy = false
                            }
                        }
                    }
                    if (busy) CircularProgressIndicator()
                }
            } else {
                PreviewBox(preview!!, colors)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LawhatiButton("استبدال ✓", colors, primary = true) {
                        LawhatiTextOps.replaceSentence(src, preview!!)
                        LawhatiState.close()
                    }
                    LawhatiButton("إلغاء", colors) { preview = null }
                }
            }
        }
        error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = Color(0xFFB3261E), fontSize = 14.sp)
        }
    }
}

// ----------------------------------------------------------------- improve

@Composable
private fun ImprovePanel(colors: LawhatiColors) {
    PanelHeader("✨ تحسين الصياغة", colors)
    if (KeyMissingNotice(colors)) return
    val prefs by FlorisPreferenceStore
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf(LawhatiTextOps.captureMessage()) }
    var preview by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val modes = listOf(
        "✨ تحسين الصياغة" to "polish",
        "تصحيح لغوي" to "grammar",
        "رسمي" to "formal",
        "ودود" to "friendly",
    )

    DisclosureGate(colors, "نص رسالتك") { guard ->
        val msg = message
        if (msg == null) {
            Text(
                "اكتب رسالتك في الخانة (أو حدّد جزءاً منها) ثم افتح «✨ تحسين» مجدداً.",
                color = colors.muted, fontSize = 15.sp,
            )
            Spacer(Modifier.height(8.dp))
            LawhatiButton("تحديث النص", colors) {
                message = LawhatiTextOps.captureMessage()
            }
        } else if (preview == null) {
            Text(
                msg.text,
                color = colors.onSurface, fontSize = 15.sp,
                modifier = Modifier
                    .heightIn(max = 64.dp)
                    .verticalScroll(rememberScrollState()),
            )
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for ((label, mode) in modes) {
                    LawhatiButton(label, colors, enabled = !busy) {
                        guard {
                            busy = true
                            error = null
                            scope.launch {
                                try {
                                    preview = withContext(Dispatchers.IO) {
                                        Gemini.rewrite(
                                            dev.patrickgold.florisboard.lawhati.LawhatiKeyStore.decrypt(prefs.lawhati.geminiApiKey.get()),
                                            prefs.lawhati.geminiModel.get(),
                                            msg.text, mode,
                                        )
                                    }
                                } catch (e: Gemini.Fail) {
                                    error = e.msgAr
                                } catch (e: Exception) {
                                    error = "تعذّر تحسين الصياغة — حاول مجدداً"
                                }
                                busy = false
                            }
                        }
                    }
                }
                if (busy) CircularProgressIndicator()
            }
        } else {
            PreviewBox(preview!!, colors)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LawhatiButton("استبدال ✓", colors, primary = true) {
                    LawhatiTextOps.replaceMessage(msg, preview!!)
                    LawhatiState.close()
                }
                LawhatiButton("إلغاء", colors) { preview = null }
            }
        }
        error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = Color(0xFFB3261E), fontSize = 14.sp)
        }
    }
}

// ----------------------------------------------------------------- correct

@Composable
private fun CorrectPanel(colors: LawhatiColors) {
    PanelHeader("🪄 تصحيح بالذكاء", colors)
    if (KeyMissingNotice(colors)) return
    val prefs by FlorisPreferenceStore
    val scope = rememberCoroutineScope()
    val autoEnabled by prefs.lawhati.aiCorrectEnabled.collectAsState()
    val autoRun by LawhatiState.correctAutoRun.collectAsState()
    var source by remember { mutableStateOf(LawhatiTextOps.captureSentence()) }
    var preview by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var noErrors by remember { mutableStateOf(false) }

    fun runCorrect(src: LawhatiTextOps.Source) {
        busy = true
        error = null
        noErrors = false
        scope.launch {
            try {
                val out = withContext(Dispatchers.IO) {
                    Gemini.rewrite(
                        dev.patrickgold.florisboard.lawhati.LawhatiKeyStore.decrypt(prefs.lawhati.geminiApiKey.get()),
                        prefs.lawhati.geminiModel.get(),
                        src.text, "grammar",
                    )
                }
                if (out.trim() == src.text.trim()) noErrors = true else preview = out
            } catch (e: Gemini.Fail) {
                error = e.msgAr
            } catch (e: Exception) {
                error = "تعذّر التصحيح بالذكاء — حاول مجدداً"
            }
            busy = false
        }
    }

    DisclosureGate(colors, "الجملة") { guard ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text("تصحيح تلقائي عند إنهاء الجملة", color = colors.onSurface, fontSize = 15.sp)
                Text(
                    "متوقف افتراضياً؛ عند التفعيل تُعرض النتيجة للمعاينة قبل الاستبدال.",
                    color = colors.muted, fontSize = 13.sp,
                )
            }
            Switch(
                checked = autoEnabled,
                onCheckedChange = { enabled ->
                    if (enabled) {
                        guard {
                            scope.launch { prefs.lawhati.aiCorrectEnabled.set(true) }
                        }
                    } else {
                        scope.launch { prefs.lawhati.aiCorrectEnabled.set(false) }
                    }
                },
            )
        }
        Spacer(Modifier.height(8.dp))
        val src = source
        LaunchedEffect(autoRun) {
            if (autoRun && src != null && preview == null && !busy) {
                guard { runCorrect(src) }
            }
        }
        if (src == null) {
            Text(
                "اكتب جملة في الخانة ثم اضغط «تحديث النص».",
                color = colors.muted, fontSize = 15.sp,
            )
            Spacer(Modifier.height(8.dp))
            LawhatiButton("تحديث النص", colors) {
                source = LawhatiTextOps.captureSentence()
            }
        } else if (preview == null) {
            Text(
                src.text,
                color = colors.onSurface, fontSize = 15.sp,
                modifier = Modifier
                    .heightIn(max = 64.dp)
                    .verticalScroll(rememberScrollState()),
            )
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LawhatiButton("صحّح الجملة", colors, primary = true, enabled = !busy) {
                    guard { runCorrect(src) }
                }
                LawhatiButton("تحديث النص", colors) {
                    source = LawhatiTextOps.captureSentence()
                    noErrors = false
                    error = null
                }
                if (busy) CircularProgressIndicator()
            }
            if (noErrors) {
                Spacer(Modifier.height(8.dp))
                Text("لا أخطاء في الجملة ✓", color = colors.accent, fontSize = 15.sp)
            }
        } else {
            PreviewBox(preview!!, colors)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LawhatiButton("استبدال ✓", colors, primary = true) {
                    LawhatiTextOps.replaceSentence(src, preview!!)
                    LawhatiState.close()
                }
                LawhatiButton("إلغاء", colors) { preview = null }
            }
        }
        error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = Color(0xFFB3261E), fontSize = 14.sp)
        }
    }
}

// ------------------------------------------------------------------- voice

@Composable
private fun VoicePanel(colors: LawhatiColors) {
    PanelHeader("🎤 التعرف الصوتي بالذكاء", colors)
    if (KeyMissingNotice(colors)) return
    val prefs by FlorisPreferenceStore
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var translateToTurkish by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var seconds by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val recorder = remember { mutableStateOf<LawhatiVoiceRecorder?>(null) }
    val micGranted = ContextCompat.checkSelfPermission(
        context, Manifest.permission.RECORD_AUDIO,
    ) == PackageManager.PERMISSION_GRANTED

    DisposableEffect(Unit) {
        onDispose {
            recorder.value?.cancel()
            recorder.value = null
        }
    }
    LaunchedEffect(recording) {
        seconds = 0
        while (recording) {
            delay(1000)
            seconds += 1
            if (seconds >= 120) break
        }
    }

    if (!micGranted) {
        Text(
            "يحتاج التعرف الصوتي إذن الميكروفون — امنحه من إعدادات «لوحتي — الذكاء».",
            color = colors.onSurface, fontSize = 15.sp,
        )
        Spacer(Modifier.height(8.dp))
        LawhatiButton("فتح الإعدادات", colors, primary = true) {
            LawhatiState.close()
            FlorisImeService.launchSettings()
        }
        return
    }

    DisclosureGate(colors, "تسجيلك الصوتي") { guard ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LawhatiChip("نص كما هو", !translateToTurkish, colors) {
                translateToTurkish = false
            }
            LawhatiChip("ترجمة إلى التركية", translateToTurkish, colors) {
                translateToTurkish = true
            }
        }
        Spacer(Modifier.height(10.dp))
        if (preview != null) {
            PreviewBox(preview!!, colors)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LawhatiButton("إدراج ✓", colors, primary = true) {
                    LawhatiTextOps.insertText(preview!!)
                    LawhatiState.close()
                }
                LawhatiButton("إلغاء", colors) { preview = null }
            }
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!recording) {
                    LawhatiButton("🔴 ابدأ التسجيل", colors, primary = true, enabled = !busy) {
                        guard {
                            error = null
                            val file = File(context.cacheDir, "lawhati_voice.wav")
                            val rec = LawhatiVoiceRecorder()
                            if (rec.start(file)) {
                                recorder.value = rec
                                recording = true
                            } else {
                                error = "تعذّر بدء التسجيل — تحقق من إذن الميكروفون"
                            }
                        }
                    }
                } else {
                    Text(
                        "🔴 جارٍ التسجيل ${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}",
                        color = colors.onSurface, fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    LawhatiButton("إيقاف ✓", colors, primary = true) {
                        recording = false
                        val file = recorder.value?.stop()
                        recorder.value = null
                        if (file == null) {
                            error = "التسجيل قصير جداً — اضغط الميكروفون وتكلم ثم أوقف"
                        } else {
                            busy = true
                            scope.launch {
                                try {
                                    val out = withContext(Dispatchers.IO) {
                                        val bytes = file.readBytes()
                                        Gemini.transcribe(
                                            dev.patrickgold.florisboard.lawhati.LawhatiKeyStore.decrypt(prefs.lawhati.geminiApiKey.get()),
                                            prefs.lawhati.geminiModel.get(),
                                            bytes, "audio/wav",
                                            if (translateToTurkish) "tr" else null,
                                        )
                                    }
                                    if (translateToTurkish) {
                                        preview = out
                                    } else {
                                        LawhatiTextOps.insertText(out)
                                        LawhatiState.close()
                                    }
                                } catch (e: Gemini.Fail) {
                                    error = e.msgAr
                                } catch (e: Exception) {
                                    error = "تعذّر تحويل الصوت — حاول مجدداً"
                                } finally {
                                    file.delete()
                                    busy = false
                                }
                            }
                        }
                    }
                    LawhatiButton("إلغاء", colors) {
                        recording = false
                        recorder.value?.cancel()
                        recorder.value = null
                    }
                }
                if (busy) {
                    CircularProgressIndicator()
                    Text("جارٍ التحويل إلى نص…", color = colors.muted, fontSize = 14.sp)
                }
            }
        }
        error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = Color(0xFFB3261E), fontSize = 14.sp)
        }
    }
}


/** Language picker opened by long-pressing the spacebar. */
@Composable
private fun LanguagePanel(colors: LawhatiColors) {
    val prefs by FlorisPreferenceStore
    val current by prefs.lawhati.keyboardLayout.collectAsState()
    val scope = rememberCoroutineScope()
    Column(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("لغة لوحة المفاتيح", color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("ar" to "العربية", "tr" to "Türkçe", "en" to "English").forEach { (code, label) ->
                LawhatiChip(label, selected = current == code, colors = colors) {
                    scope.launch { prefs.lawhati.keyboardLayout.set(code) }
                    LawhatiState.close()
                }
            }
        }
        Text(
            "تلميح: اسحب المسطرة يميناً أو يساراً لتبديل اللغة بسرعة.",
            color = colors.muted, fontSize = 13.sp,
        )
    }
}
