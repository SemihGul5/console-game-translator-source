package com.abrebostudio.consolegametranslator

import android.app.Activity
import com.google.android.play.core.review.ReviewManagerFactory

/**
 * Google Play's own rating window over [activity]. Answers false when Play cannot offer it (no Play Store, offline,
 * not installed from Play); true says it was asked for, as Play never tells whether it was shown or used.
 */
internal fun requestStoreReview(activity: Activity?, done: (Boolean) -> Unit) {
    if (activity == null || activity.isFinishing || activity.isDestroyed) return done(false)
    val manager = ReviewManagerFactory.create(activity)
    manager.requestReviewFlow().addOnCompleteListener { request ->
        if (!request.isSuccessful || activity.isFinishing || activity.isDestroyed) {
            done(false)
        } else {
            manager.launchReviewFlow(activity, request.result).addOnCompleteListener { done(it.isSuccessful) }
        }
    }
}
