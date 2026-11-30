package app.androidrik.rikkahub.data.datastore

import kotlinx.serialization.Serializable

/** Device-wide pacing; read at execution time so the cached phone tool follows setting changes. */
@Serializable
enum class PhoneUseSpeed(val settleMillis: Long, val openAppMillis: Long, val swipeMillis: Long) {
    FAST(400, 800, 250),
    STANDARD(800, 1500, 350),
    SLOW(1500, 2500, 500),
}
