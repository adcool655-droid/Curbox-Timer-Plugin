package neth.iecal.curboxtablepresence

import android.graphics.Bitmap

/** The plain build has no streaming and no INTERNET permission. */
object Stream {
    const val available = false
    var enabled = false
    val active = false
    fun offer(frame: Bitmap) {}
}
