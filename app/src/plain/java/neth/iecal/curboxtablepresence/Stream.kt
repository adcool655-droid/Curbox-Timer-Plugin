package neth.iecal.curboxtablepresence

import android.graphics.Bitmap

/** Plain build: no streaming and no networking. Mirrors the members shared code uses. */
object Stream {
    const val available = false
    var enabled = false
    var wifi = false
    var token = ""
    val active = false
    fun offer(frame: Bitmap) {}
    fun address(): String? = null
}
