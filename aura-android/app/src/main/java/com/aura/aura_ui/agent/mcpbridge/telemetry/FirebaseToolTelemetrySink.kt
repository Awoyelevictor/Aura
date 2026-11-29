package com.aura.aura_ui.agent.mcpbridge.telemetry

import android.util.Log
import com.aura.aura_ui.AuraApplication
import com.aura.aura_ui.data.preferences.DiagnosticsStore
import com.aura.aura_ui.remote.AuraSupabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Compatibility-named telemetry sink. Reports only tool name, elapsed time and success state.
 * Tool arguments, results, screen content and user messages are never transmitted.
 */
class FirebaseToolTelemetrySink : ToolTelemetrySink {
    override fun reportToolCall(toolName: String, durationMs: Long, success: Boolean) {
        val context = AuraApplication.instance
        if (!runCatching { DiagnosticsStore.isEnabled(context) }.getOrDefault(false)) return
        scope.launch {
            runCatching {
                AuraSupabase.reportEvent(
                    context,
                    "tool_call",
                    JSONObject()
                        .put("tool_name", toolName.take(64))
                        .put("duration_ms", durationMs.coerceAtLeast(0L))
                        .put("success", success),
                )
            }.onFailure { Log.w(TAG, "Tool telemetry failed: ${it.message}") }
        }
    }

    companion object {
        private const val TAG = "AuraToolTelemetry"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val shared: FirebaseToolTelemetrySink by lazy { FirebaseToolTelemetrySink() }
    }
}
