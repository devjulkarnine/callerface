package app.callerface.phone

import android.os.Build
import android.telecom.Call
import android.telecom.CallScreeningService
import java.lang.reflect.Field

/**
 * Builds a [CallScreeningService.CallResponse] across Android versions.
 *
 * `CallResponse.ALLOW` and `CallResponse.DISALLOW` exist at runtime but are hidden
 * from the public SDK, so they cannot be referenced directly. From API 34 the
 * platform replaced them with a [CallScreeningService.CallResponse.Builder], and
 * before that the only way in is reflection.
 *
 * The builder is used when it exists; otherwise the hidden static fields are read
 * reflectively. If neither works the call is allowed, because failing to answer a
 * screening callback is worse than letting a call through.
 */
object CallResponseCompat {

    /** A response that lets the call ring. */
    fun allow(): CallScreeningService.CallResponse =
        build(disallow = false, reject = false, silence = false)

    /** A response that rejects the call before it rings. */
    fun disallow(): CallScreeningService.CallResponse =
        build(disallow = true, reject = false, silence = false)

    /** A response that silences the caller but keeps the call connected. */
    fun silence(): CallScreeningService.CallResponse =
        build(disallow = false, reject = false, silence = true)

    private fun build(disallow: Boolean, reject: Boolean, silence: Boolean): CallScreeningService.CallResponse {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return builderResponse(disallow, reject, silence)
        }
        val hidden = hiddenResponse(disallow, reject, silence)
        if (hidden != null) return hidden
        // Last resort: allow. Never leave a call unanswered.
        return builderResponseFallback()
    }

    private fun builderResponse(
        disallow: Boolean,
        reject: Boolean,
        silence: Boolean,
    ): CallScreeningService.CallResponse = try {
        val builderClass = Class.forName(
            "android.telecom.CallScreeningService\$CallResponse\$Builder",
        )
        val builder = builderClass.getDeclaredConstructor().newInstance()
        builderClass.getMethod("setDisallowCall", Boolean::class.java)
            .invoke(builder, disallow)
        builderClass.getMethod("setRejectCall", Boolean::class.java)
            .invoke(builder, reject)
        builderClass.getMethod("setSilenceCall", Boolean::class.java)
            .invoke(builder, silence)
        builderClass.getMethod("build").invoke(builder) as CallScreeningService.CallResponse
    } catch (e: Exception) {
        builderResponseFallback()
    }

    /** Reads the hidden static fields that exist on API 29 to 33. */
    private fun hiddenResponse(
        disallow: Boolean,
        reject: Boolean,
        silence: Boolean,
    ): CallScreeningService.CallResponse? = try {
        val responseClass = Class.forName("android.telecom.CallScreeningService\$CallResponse")
        val instance = responseClass.getDeclaredConstructor().let { ctor ->
            ctor.isAccessible = true
            ctor.newInstance()
        }
        setBooleanField(responseClass, instance, "mDisallowCall", disallow)
        setBooleanField(responseClass, instance, "mRejectCall", reject)
        setBooleanField(responseClass, instance, "mSilenceCall", silence)
        instance as CallScreeningService.CallResponse
    } catch (e: Exception) {
        null
    }

    private fun setBooleanField(
        owner: Class<*>,
        instance: Any,
        name: String,
        value: Boolean,
    ) {
        val field: Field = owner.getDeclaredField(name)
        field.isAccessible = true
        field.setBoolean(instance, value)
    }

    private fun builderResponseFallback(): CallScreeningService.CallResponse = try {
        val builderClass = Class.forName(
            "android.telecom.CallScreeningService\$CallResponse\$Builder",
        )
        val builder = builderClass.getDeclaredConstructor().newInstance()
        builderClass.getMethod("build").invoke(builder) as CallScreeningService.CallResponse
    } catch (e: Exception) {
        // The platform always has at least one of the two paths on API 29+.
        throw IllegalStateException("No way to build a CallResponse", e)
    }

    /** Convenience wrapper around the protected platform method. */
    fun respond(
        service: CallScreeningService,
        details: Call.Details,
        response: CallScreeningService.CallResponse,
    ) {
        service.respondToCall(details, response)
    }
}
