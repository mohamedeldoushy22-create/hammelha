package com.eldoushy.tanzeel

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal

/**
 * قفل التطبيق: بصمة الموبايل، ولو مفيش بصمة بيستخدم قفل الشاشة (رقم سري أو نمط).
 * مفيش أي حساب ولا كلمة سر جوه التطبيق، ومفيش بيانات بتطلع منه.
 *
 * القفل بيفضل مفتوح طول ما هو شغال، وبيقفل تاني بعد المهلة اللي المستخدم بيختارها.
 */
object Lock {

    const val RC_CREDENTIAL = 7712

    /** وقت آخر فتح ناجح، بالملي ثانية. صفر معناها مقفول. */
    @Volatile var unlockedAt: Long = 0L

    private var pending: ((Boolean) -> Unit)? = null
    private var signal: CancellationSignal? = null

    /** هل الموبايل فيه قفل شاشة أصلاً؟ */
    fun deviceSecure(ctx: Context): Boolean = try {
        val km = ctx.getSystemService(KeyguardManager::class.java)
        km != null && km.isDeviceSecure
    } catch (t: Throwable) {
        false
    }

    /** لازم نطلب فتح القفل دلوقتي؟ */
    fun shouldLock(ctx: Context, prefs: Prefs): Boolean {
        if (!prefs.lockEnabled) return false
        if (!deviceSecure(ctx)) return false
        val at = unlockedAt
        if (at == 0L) return true
        return System.currentTimeMillis() - at > prefs.lockTimeout * 1000L
    }

    fun markUnlocked() {
        unlockedAt = System.currentTimeMillis()
    }

    fun markLocked() {
        unlockedAt = 0L
    }

    /**
     * بيطلب الفتح. النتيجة بترجع مرة واحدة: true يعني اتفتح.
     * لو المستخدم لغى أو فشل، بترجع false.
     */
    fun authenticate(act: Activity, onResult: (Boolean) -> Unit) {
        pending = onResult
        val sdk = Build.VERSION.SDK_INT
        if (sdk >= 28) {
            try {
                val builder = BiometricPrompt.Builder(act)
                    .setTitle(act.getString(R.string.lock_prompt_title))
                    .setSubtitle(act.getString(R.string.lock_prompt_sub))
                when {
                    sdk >= 30 -> builder.setAllowedAuthenticators(
                        BiometricManager.Authenticators.BIOMETRIC_WEAK or
                            BiometricManager.Authenticators.DEVICE_CREDENTIAL
                    )
                    sdk == 29 -> {
                        @Suppress("DEPRECATION")
                        builder.setDeviceCredentialAllowed(true)
                    }
                    else -> builder.setNegativeButton(
                        act.getString(R.string.common_cancel), act.mainExecutor
                    ) { _, _ -> finish(false) }
                }
                val cs = CancellationSignal()
                signal = cs
                builder.build().authenticate(cs, act.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        finish(true)
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        // مفيش بصمة على الجهاز أو اتلغى: نجرب قفل الموبايل
                        if (sdk == 28) credential(act) else finish(false)
                    }
                })
                return
            } catch (t: Throwable) {
                // لو البصمة مش متاحة لأي سبب، بنكمّل بقفل الموبايل
            }
        }
        credential(act)
    }

    private fun credential(act: Activity) {
        try {
            val km = act.getSystemService(KeyguardManager::class.java)
            val i = km?.createConfirmDeviceCredentialIntent(
                act.getString(R.string.lock_prompt_title),
                act.getString(R.string.lock_prompt_sub)
            )
            if (i != null) {
                act.startActivityForResult(i, RC_CREDENTIAL)
            } else {
                finish(false)
            }
        } catch (t: Throwable) {
            finish(false)
        }
    }

    /** بترجع true لو النتيجة دي بتاعة القفل. */
    fun onActivityResult(requestCode: Int, resultCode: Int): Boolean {
        if (requestCode != RC_CREDENTIAL) return false
        finish(resultCode == Activity.RESULT_OK)
        return true
    }

    fun cancel() {
        try { signal?.cancel() } catch (t: Throwable) { }
        signal = null
        pending = null
    }

    private fun finish(ok: Boolean) {
        val p = pending
        pending = null
        signal = null
        if (ok) markUnlocked()
        try { p?.invoke(ok) } catch (t: Throwable) { }
    }
}
