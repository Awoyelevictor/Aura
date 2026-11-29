package com.aura.aura_ui.telemetry

import android.content.Context
import android.util.Log
import com.aura.aura_ui.agent.llm.LlmEndpointCatalog
import com.aura.aura_ui.data.preferences.DiagnosticsStore
import com.aura.aura_ui.mcp.bridge.ProviderKeyStore
import com.aura.aura_ui.remote.AuraSupabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

/** Privacy-scoped usage telemetry. No task text, screen content, contacts or tool arguments are sent. */
object AuraAnalytics {
    private const val TAG = "AuraAnalytics"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mcpSessionStartMs = AtomicLong(0L)
    private val mcpToolCalls = AtomicLong(0L)

    fun assistantOpened(context: Context, source: String) =
        log(context, "aura_open") { put("source", source) }

    fun agentTask(
        context: Context,
        source: String,
        outcome: String,
        steps: Int,
        toolFailures: Int,
        durationMs: Long,
        failure: Throwable? = null,
    ) = log(context, "agent_task") {
        put("source", source)
        put("outcome", outcome)
        put("steps", steps)
        put("tool_failures", toolFailures)
        put("duration_band", AnalyticsBuckets.durationBand(durationMs))
        put("provider", providerFamily(context))
        failure?.let { put("error_category", AnalyticsBuckets.errorCategory(it.javaClass.name, it.message)) }
    }

    fun mcpSessionStarted(platform: String?) {
        val context = appContext() ?: return
        mcpSessionStartMs.set(System.currentTimeMillis())
        mcpToolCalls.set(0L)
        log(context, "mcp_session_start") { put("pc_os", AnalyticsBuckets.pcOs(platform)) }
    }

    fun mcpToolCall() { mcpToolCalls.incrementAndGet() }

    fun mcpSessionEnded() {
        val context = appContext() ?: return
        val started = mcpSessionStartMs.getAndSet(0L)
        if (started == 0L) return
        log(context, "mcp_session_end") {
            put("duration_band", AnalyticsBuckets.durationBand(System.currentTimeMillis() - started))
            put("tool_calls", mcpToolCalls.getAndSet(0L))
        }
    }

    fun mcpPairing(approved: Boolean) {
        val context = appContext() ?: return
        log(context, if (approved) "mcp_paired" else "mcp_connect_denied") {}
    }

    fun onboardingStep(context: Context, step: Int) =
        log(context, "onboarding_step") { put("step", step) }

    fun onboardingComplete(context: Context) = log(context, "onboarding_complete") {}

    private fun appContext(): Context? =
        runCatching<Context> { com.aura.aura_ui.AuraApplication.instance }.getOrNull()

    private fun providerFamily(context: Context): String = runCatching {
        val id = ProviderKeyStore(context).getSelectedEndpointId()
        AnalyticsBuckets.providerFamily(id, LlmEndpointCatalog.builtinById(id) != null)
    }.getOrDefault("unknown")

    private inline fun log(context: Context, event: String, params: JSONObject.() -> Unit) {
        if (!runCatching { DiagnosticsStore.isEnabled(context) }.getOrDefault(false)) return
        val payload = JSONObject().apply(params)
        scope.launch {
            runCatching { AuraSupabase.reportEvent(context.applicationContext, event, payload) }
                .onFailure { Log.w(TAG, "Could not report $event: ${it.message}") }
        }
    }
}
