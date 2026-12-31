package app.renotion

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import app.renotion.export.Choice
import app.renotion.i18n.UiText
import app.renotion.i18n.txt

enum class Feature(@StringRes val label: Int, val supportsOpenGl: Boolean) {
    FlowHigh(R.string.feature_flow_high, supportsOpenGl = false),
    AiSmooth(R.string.export_interpolation_ai, supportsOpenGl = false),
    AiEnhance(R.string.feature_ai_enhance, supportsOpenGl = false),
    BestCutout(R.string.feature_best_cutout, supportsOpenGl = false),
}

internal fun <T> globalState(make: () -> T): T = Snapshot.global { Snapshot.withMutableSnapshot(make) }

internal fun <T> stateReadableFromOpenSnapshots(value: T) = globalState { mutableStateOf(value) }

object Tier {
    var openGl by stateReadableFromOpenSnapshots(false)

    fun has(feature: Feature): Boolean = !openGl || feature.supportsOpenGl


    fun reason(feature: Feature): UiText? = if (has(feature)) null else txt(R.string.tier_needs_vulkan)

    fun <T> choice(value: T, feature: Feature): Choice<T> = Choice(value, reason(feature), risky = !has(feature))

    @Volatile var unlocked: Set<Feature> = emptySet()

    fun runs(feature: Feature): Boolean = has(feature) || feature in unlocked

    fun risk(feature: Feature): Risk? = reason(feature)?.let { Risk(feature, it) }

    private val unlockCounts = mutableMapOf<Feature, Int>()

    suspend fun <T> unlocking(features: Collection<Feature>, block: suspend () -> T): T {
        val unique = features.toSet()
        synchronized(this) {
            for (f in unique) unlockCounts[f] = (unlockCounts[f] ?: 0) + 1
            unlocked = unlockCounts.keys.toSet()
        }
        try {
            return block()
        } finally {
            synchronized(this) {
                for (f in unique) {
                    val left = (unlockCounts[f] ?: 1) - 1
                    if (left <= 0) unlockCounts.remove(f) else unlockCounts[f] = left
                }
                unlocked = unlockCounts.keys.toSet()
            }
        }
    }
}

data class Risk(val key: Any, val reason: UiText)

class RiskAsk(val risks: List<Risk>, val proceed: () -> Unit)

class Unlock {
    private var confirmed = emptySet<Any>()

    fun confirm(risks: List<Risk>) { confirmed = confirmed + risks.map { it.key } }

    fun pending(risks: List<Risk>): List<Risk> = risks.filter { it.key !in confirmed }

    fun spend() { confirmed = emptySet() }
}
