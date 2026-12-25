package smallthingz.ui.email

/**
 * Ownership cell for asynchronous reader requests. Retirement detaches the
 * old handle before its cancellation; late cleanup may clear a handle only
 * when both its identity and view epoch still match.
 */
class ReaderSourceJob<T : Any> {
    var current: T? = null

    fun retire(): T? = current.also { current = null }

    fun clearIf(job: T?, requestEpoch: Long, viewEpoch: Long): Boolean {
        if (job == null || current !== job || requestEpoch != viewEpoch) return false
        current = null
        return true
    }
}
