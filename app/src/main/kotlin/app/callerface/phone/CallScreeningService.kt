package app.callerface.phone

import android.telecom.Call
import android.telecom.CallScreeningService
import app.callerface.core.block.BlockEngine
import app.callerface.core.model.CallerIdentity
import app.callerface.core.model.LookupOutcome
import app.callerface.core.model.SpamVerdict
import app.callerface.core.util.PhoneNumbers
import app.callerface.data.prefs.SettingsStore
import app.callerface.data.repo.LookupRepository
import app.callerface.phone.ui.CallerCardNotifier
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Screens every incoming call.
 *
 * The service never blocks on the network. The decision is made from local rules
 * inside the platform's screening callback, which Android allows roughly five
 * seconds, and the network lookup runs afterwards to enrich the caller card.
 */
@AndroidEntryPoint
class CallScreeningService : CallScreeningService() {

    @Inject lateinit var blockEngine: BlockEngine
    @Inject lateinit var lookupRepository: LookupRepository
    @Inject lateinit var settingsStore: SettingsStore
    @Inject lateinit var notifier: CallerCardNotifier

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onScreenCall(call: Call.Details) {
        val details = call
        val rawNumber = details.handle?.schemeSpecificPart ?: ""
        val number = PhoneNumbers.toE164(rawNumber, region())
        if (number.isEmpty()) return

        scope.launch {
            val settings = settingsStore.snapshot()

            // 1. Local rules decide the block, fast.
            val decision = blockEngine.screenLocally(number)

            if (decision.shouldBlock) {
                CallResponseCompat.respond(
                    this@CallScreeningService,
                    details,
                    CallResponseCompat.disallow(),
                )
                notifier.showBlocked(number, decision)
                return@launch
            }

            // 2. Allow the call through, then enrich in the background.
            CallResponseCompat.respond(
                this@CallScreeningService,
                details,
                CallResponseCompat.allow(),
            )

            if (!settings.showCallerCard) return@launch

            // 3. Show whatever we already know, instantly.
            lookupRepository.cached(number)?.let { cached ->
                notifier.showCaller(number, cached, isLive = false)
            }

            // 4. Resolve the rest in the background.
            when (val outcome = lookupRepository.lookup(number)) {
                is LookupOutcome.Found -> {
                    val identity = outcome.identity
                    val liveDecision = blockEngine.screen(number, identity)
                    if (liveDecision.shouldBlock && settings.protectionEnabled) {
                        notifier.showBlocked(number, liveDecision)
                    }
                    notifier.showCaller(number, identity, isLive = true)
                }
                LookupOutcome.NotFound -> {
                    notifier.showUnknown(number)
                }
                is LookupOutcome.Failed -> {
                    // A failed lookup is not a clean number. Say so.
                    notifier.showLookupFailed(number)
                }
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun region(): String = settingsStore.snapshot().region
}
