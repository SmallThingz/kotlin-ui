package smallthingz.ui.email

/** Only the original active reader instance/page generation may hand a
 * prepared document to the system print manager. Once handed off, the print
 * adapter owns its independent renderer, not the reader view. */
class ReaderPrintAdmission<T : Any>(private val page: T, private val epoch: Long) {
    fun admits(activePage: T?, currentEpoch: Long): Boolean =
        activePage === page && currentEpoch == epoch
}
