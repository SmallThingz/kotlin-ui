package smallthingz.ui.email

/** CSS body width (not physical pixels), plus the actual reader surface theme. */
data class ReaderPane(val width: Int, val dark: Boolean)

/** Only an exact visible original/revision and still-current look may commit a passive projection. */
data class ReaderResponsiveReceipt<T:Any>(
    private val page:T, private val original:Long, private val epoch:Long,
    private val pane:ReaderPane, val look:String
) {
    fun admits(current:T?,id:Long?,revision:Long,target:ReaderPane?,appliedLook:String,visibleHtml:Boolean):Boolean =
        visibleHtml && page===current && original==id && epoch==revision && pane==target && look==appliedLook

    fun ownsRequest(current:T?,revision:Long,target:ReaderPane?,owner:Any?,job:Any?):Boolean =
        page===current && epoch==revision && pane==target && job!=null && owner===job
}
