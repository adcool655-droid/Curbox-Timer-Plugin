package neth.iecal.curboxtablepresence

import android.graphics.Bitmap

/** The offline build has no network code. Same shape as the online one, doing nothing. */
object Stream {
    const val available = false
    var token = ""
    var enabled = false
    var wifi = false
    const val active = false
    fun offer(frame: Bitmap) = Unit
    fun address(): String? = null
}
