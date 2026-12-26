package np.org.nepaltiptotoe

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Zero-Compose fallback diagnostic screen displayed if an unexpected fatal error occurs. */
class CrashActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val trace = intent.getStringExtra(EXTRA_TRACE) ?: "No crash trace available."
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B1320"))
            setPadding(32, 64, 32, 48)
        }
        val title = TextView(this).apply {
            text = "Nepal Tip-to-Toe — Runtime Diagnostic"
            setTextColor(Color.parseColor("#F59E0B"))
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
        }
        val copyBtn = Button(this).apply {
            text = "Copy Full Stack Trace"
            setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("NepalCrash", trace))
                Toast.makeText(this@CrashActivity, "Stack trace copied", Toast.LENGTH_SHORT).show()
            }
        }
        val body = TextView(this).apply {
            text = trace
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(0, 20, 0, 20)
        }
        root.addView(title)
        root.addView(copyBtn)
        root.addView(ScrollView(this).apply { addView(body) })
        setContentView(root)
    }

    companion object {
        const val EXTRA_TRACE = "crash_trace"
    }
}
