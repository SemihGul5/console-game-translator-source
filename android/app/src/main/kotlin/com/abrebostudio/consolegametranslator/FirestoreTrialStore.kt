package com.abrebostudio.consolegametranslator

import android.os.SystemClock
import com.google.android.gms.tasks.Tasks
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import java.util.Date

/**
 * One immutable end time per Google account; no heartbeat or usage writes.
 * A new trial also claims its PSN account, phone and PS5 (see [TrialClaims]),
 * so switching to a fresh Google account does not grant another trial.
 */
internal class FirestoreTrialStore(private val claims: () -> TrialClaims) {
    data class Result(val uid: String, val expiresAtMs: Long?, val serverNowMs: Long,
                      val requestStartedElapsedMs: Long, val durationMinutes: Int?,
                      val usedElsewhere: Boolean = false)

    private fun configuration() = FirebaseFirestore.getInstance()
        .collection("appConfig").document("freeTrial")
    private fun claim(id: String) = FirebaseFirestore.getInstance().collection("trialClaims").document(id)

    fun loadConfiguration(success: (Int) -> Unit, failure: (Exception) -> Unit) {
        configuration().get(Source.SERVER).addOnSuccessListener { snapshot ->
            val minutes = try { FreeTrialPolicy.minutes(snapshot.get("durationMinutes")) }
            catch (error: Exception) { failure(error); return@addOnSuccessListener }
            success(minutes)
        }.addOnFailureListener(failure)
    }

    /**
     * A free claim reads as missing; one owned by another Google account is
     * unreadable. Answers true/false, or null when the check itself failed.
     */
    private fun claimedByAnotherAccount(ids: List<String>, done: (Boolean?) -> Unit) {
        if (ids.isEmpty()) { done(false); return }
        val reads = ids.map { claim(it).get(Source.SERVER) }
        Tasks.whenAllComplete(reads).addOnCompleteListener {
            var taken = false
            for (read in reads) {
                if (read.isSuccessful) continue
                val code = (read.exception as? FirebaseFirestoreException)?.code
                if (code == FirebaseFirestoreException.Code.PERMISSION_DENIED) taken = true
                else { done(null); return@addOnCompleteListener }
            }
            done(taken)
        }
    }

    fun load(startIfMissing: Boolean, success: (Result) -> Unit, failure: (Exception) -> Unit) {
        val user = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
        val subject = user?.providerData?.firstOrNull { it.providerId == "google.com" }?.uid
        if (user == null || subject.isNullOrBlank()) {
            failure(IllegalStateException("Deneme için Google hesabınla giriş yap."))
            return
        }
        val owned = runCatching { claims() }.getOrDefault(TrialClaims.NONE)
        val before = SystemClock.elapsedRealtime()
        // Firebase's signed token issuance time gives server UTC without a
        // Firestore clock document/write or dependence on the phone's clock.
        user.getIdToken(true).addOnSuccessListener { token ->
            val issuedAtMs = token.issuedAtTimestamp * 1000L
            if (issuedAtMs <= 0L) { failure(IllegalStateException("Hesap zamanı doğrulanamadı.")); return@addOnSuccessListener }
            fun result(expiresAtMs: Long?, minutes: Int?, usedElsewhere: Boolean = false) =
                // iat is rounded down to seconds. Round up for checking and
                // anchor before network I/O so access cannot exceed its deadline.
                Result(user.uid, expiresAtMs, issuedAtMs + 1000L, before, minutes, usedElsewhere)
            fun usedElsewhere() = result(null, null, usedElsewhere = true)
            val ref = FirebaseFirestore.getInstance().collection("translationTrials").document(subject)
            FirebaseFirestore.getInstance().runTransaction { tx ->
                val snapshot = tx.get(ref)
                if (snapshot.exists()) {
                    Pair(snapshot.getTimestamp("expiresAt")?.toDate()?.time
                        ?: throw IllegalStateException("Deneme kaydı geçersiz."), null)
                } else if (startIfMissing) {
                    check(owned.canStart) { "Deneme için PSN hesabı bağlantısı gerekiyor." }
                    // Read inside this transaction too: a changed offer must never
                    // create a deadline from an old cached campaign duration.
                    val minutes = FreeTrialPolicy.minutes(tx.get(configuration()).get("durationMinutes"))
                    val end = issuedAtMs + minutes * 60_000L
                    val trial = mutableMapOf<String, Any>("expiresAt" to Timestamp(Date(end)),
                        "psnClaim" to owned.psn!!)
                    owned.device?.let { trial["deviceClaim"] = it }
                    owned.console?.let { trial["consoleClaim"] = it }
                    tx.set(ref, trial)
                    // Create-only in rules: a claim held by another account fails the whole commit.
                    owned.all.forEach { tx.set(claim(it), mapOf("subject" to subject)) }
                    Pair(end, minutes)
                } else Pair(null, null)
            }.addOnSuccessListener { trial ->
                if (trial.first != null) { success(result(trial.first, trial.second)); return@addOnSuccessListener }
                // Unused on this Google account: show "already used" before the
                // user connects, if this PSN account, phone or PS5 had a trial.
                claimedByAnotherAccount(owned.all) { taken ->
                    success(if (taken == true) usedElsewhere() else result(null, null))
                }
            }.addOnFailureListener { error ->
                if (!startIfMissing || owned.all.isEmpty()) { failure(error); return@addOnFailureListener }
                claimedByAnotherAccount(owned.all) { taken ->
                    if (taken == true) success(usedElsewhere()) else failure(error)
                }
            }
        }.addOnFailureListener(failure)
    }
}
