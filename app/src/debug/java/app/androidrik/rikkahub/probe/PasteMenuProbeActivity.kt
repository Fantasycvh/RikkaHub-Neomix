package app.androidrik.rikkahub.probe

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Debug-only probe: renders a Compose text field so the text selection toolbar can be opened by a
 * long press. Used to check whether the paste-menu path survives a READ_CLIPBOARD denial.
 *
 * Extras: `stateApi` (boolean) renders the `TextFieldState` overload instead of the value overload;
 * `seed` (boolean) puts `clipboard-text` into the clipboard first, so the toolbar's paste item has
 * something to show when reading is allowed (and is expected to vanish when it is denied).
 * Logs `PASTE-PROBE-READY` on tag `CLIP-PROBE` once the field is on screen.
 */
class PasteMenuProbeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val stateApi = intent.getBooleanExtra("stateApi", false)
        val seed = intent.getBooleanExtra("seed", false)
        if (seed) {
            val result = runCatching {
                (getSystemService(ClipboardManager::class.java))
                    ?.setPrimaryClip(ClipData.newPlainText("probe", "clipboard-text"))
            }
            Log.e(TAG, "PASTE-PROBE-SEED ok=${result.isSuccess} err=${result.exceptionOrNull()}")
        }
        setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    val textStyle = TextStyle(fontSize = 24.sp, color = Color.Black)
                    if (stateApi) {
                        val state = rememberTextFieldState("hello world")
                        BasicTextField(
                            state = state,
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                            textStyle = textStyle,
                        )
                    } else {
                        var value by remember { mutableStateOf("hello world") }
                        BasicTextField(
                            value = value,
                            onValueChange = { value = it },
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                            textStyle = textStyle,
                        )
                    }
                }
            }
        }
        Handler(Looper.getMainLooper()).postDelayed({
            Log.e(TAG, "PASTE-PROBE-READY stateApi=$stateApi")
        }, 1_500)
    }

    private companion object {
        const val TAG = "CLIP-PROBE"
    }
}
