/*
 * «لوحتي» fork addition. FlorisBoard is licensed under the Apache License,
 * Version 2.0; see LICENSE and the About screen for attribution.
 */

package dev.patrickgold.florisboard.lawhati

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.patrickgold.florisboard.app.FlorisPreferenceStore
import dev.patrickgold.florisboard.app.components.FlorisScreenNg
import dev.patrickgold.florisboard.app.components.ScrollableScreenColumn
import dev.patrickgold.jetpref.datastore.model.collectAsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Gemini models offered in the picker; default is the first entry. */
val LawhatiGeminiModels = listOf(
    "gemini-3.8-flash",
    "gemini-3.5-flash-lite",
    "gemini-4-hydrogen",
)

@Composable
fun LawhatiSettingsScreen() {
    val prefs by FlorisPreferenceStore
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val savedKey by prefs.lawhati.geminiApiKey.collectAsState()
    // Migrate a legacy plaintext key to Keystore-encrypted form.
    LaunchedEffect(savedKey) {
        if (savedKey.isNotBlank() && !LawhatiKeyStore.isEncrypted(savedKey)) {
            prefs.lawhati.geminiApiKey.set(LawhatiKeyStore.encryptForStorage(savedKey))
        }
    }
    val model by prefs.lawhati.geminiModel.collectAsState()
    val aiCorrectEnabled by prefs.lawhati.aiCorrectEnabled.collectAsState()
    val keyboardLayout by prefs.lawhati.keyboardLayout.collectAsState()

    var keyInput by remember(savedKey) { mutableStateOf(LawhatiKeyStore.decrypt(savedKey)) }
    var keyVisible by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var micGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted -> micGranted = granted }

    FlorisScreenNg(
        title = "لوحتي — الذكاء",
        previewFieldVisible = false,
    ) { contentPadding ->
        ScrollableScreenColumn(contentPadding) {
            Text(
                text = "ميزات الذكاء (ترجمة عربي⇄تركي، شات، تحسين، تصحيح، صوت) تعمل بمفتاح Gemini الخاص بك. " +
                    "المفتاح يُحفظ على جهازك فقط، ولا يُرسل إلا إلى Google عند ضغطك زر الذكاء بنفسك. " +
                    "لا يوجد أي تتبّع ولا مفتاح مدمج في التطبيق.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(16.dp))

            OutlinedTextField(
                value = keyInput,
                onValueChange = { keyInput = it },
                label = { Text("مفتاح Gemini API") },
                singleLine = true,
                visualTransformation = if (keyVisible) {
                    androidx.compose.ui.text.input.VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { keyVisible = !keyVisible }) {
                    Text(if (keyVisible) "إخفاء" else "إظهار")
                }
                Spacer(Modifier.padding(horizontal = 4.dp))
                Button(
                    onClick = {
                        scope.launch {
                            prefs.lawhati.geminiApiKey.set(LawhatiKeyStore.encryptForStorage(keyInput.trim()))
                            status = "حُفظ المفتاح ✓"
                        }
                    },
                ) { Text("حفظ المفتاح") }
                Spacer(Modifier.padding(horizontal = 4.dp))
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        status = "جارٍ اختبار المفتاح…"
                        scope.launch {
                            prefs.lawhati.geminiApiKey.set(LawhatiKeyStore.encryptForStorage(keyInput.trim()))
                            status = try {
                                withContext(Dispatchers.IO) {
                                    Gemini.testKey(keyInput.trim(), model)
                                }
                                "المفتاح يعمل ✓ (النموذج: $model)"
                            } catch (e: Gemini.Fail) {
                                e.msgAr
                            } catch (e: Exception) {
                                "تعذّر الاختبار — تحقق من الإنترنت"
                            }
                            busy = false
                        }
                    },
                ) { Text("اختبار المفتاح") }
                if (busy) {
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    CircularProgressIndicator()
                }
            }
            status?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }

            Spacer(Modifier.height(24.dp))
            Text("نموذج Gemini", style = MaterialTheme.typography.titleMedium)
            for (candidate in LawhatiGeminiModels) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            scope.launch { prefs.lawhati.geminiModel.set(candidate) }
                        }
                        .padding(vertical = 4.dp),
                ) {
                    RadioButton(
                        selected = model == candidate,
                        onClick = {
                            scope.launch { prefs.lawhati.geminiModel.set(candidate) }
                        },
                    )
                    Text(candidate)
                }
            }

            Spacer(Modifier.height(24.dp))
            Text("لغة لوحة المفاتيح", style = MaterialTheme.typography.titleMedium)
            Text(
                "يمكنك التبديل أيضاً من زر 🌐 في الشريط العلوي للوحة.",
                style = MaterialTheme.typography.bodySmall,
            )
            for ((code, label) in listOf("ar" to "العربية", "tr" to "Türkçe", "en" to "English")) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            scope.launch { prefs.lawhati.keyboardLayout.set(code) }
                        }
                        .padding(vertical = 4.dp),
                ) {
                    RadioButton(
                        selected = keyboardLayout == code,
                        onClick = {
                            scope.launch { prefs.lawhati.keyboardLayout.set(code) }
                        },
                    )
                    Text(label)
                }
            }

            Spacer(Modifier.height(24.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("🪄 تصحيح بالذكاء", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "عند التفعيل تُرسل كل جملة تنهيها بنقطة أو ؟ إلى Gemini لتصحيحها، " +
                            "وتظهر النتيجة للمعاينة قبل الاستبدال. متوقف افتراضياً.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = aiCorrectEnabled,
                    onCheckedChange = { enabled ->
                        scope.launch { prefs.lawhati.aiCorrectEnabled.set(enabled) }
                    },
                )
            }

            Spacer(Modifier.height(24.dp))
            Text("🎤 التعرف الصوتي", style = MaterialTheme.typography.titleMedium)
            Text(
                if (micGranted) {
                    "إذن الميكروفون ممنوح ✓ — التسجيل يُرسل إلى Gemini فقط عند إيقافك التسجيل، ولا يُحفظ."
                } else {
                    "يحتاج زر الميكروفون إذن التسجيل الصوتي."
                },
                style = MaterialTheme.typography.bodySmall,
            )
            if (!micGranted) {
                Spacer(Modifier.height(8.dp))
                Button(onClick = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }) {
                    Text("منح إذن الميكروفون")
                }
            }

            Spacer(Modifier.height(32.dp))
            Text(
                "«لوحتي» مبنية على FlorisBoard مفتوح المصدر (Apache-2.0) — تفاصيل الترخيص في «حول».",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
