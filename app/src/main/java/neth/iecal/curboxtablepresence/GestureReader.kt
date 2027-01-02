package neth.iecal.curboxtablepresence

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer

/** The gestures that can start and stop a session, by MediaPipe's names. 0 in settings means off. */
val gestureNames = listOf("Thumb_Up" to "Thumbs up", "Open_Palm" to "Open palm")

/** Hand gestures from MediaPipe. Call off the main thread. */
class GestureReader(context: Context) {
    // Null if the model file is missing from assets.
    private val model = runCatching {
        GestureRecognizer.createFromOptions(context, GestureRecognizer.GestureRecognizerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("gesture_recognizer.task").build())
            .setRunningMode(RunningMode.IMAGE).setNumHands(2).build())
    }.getOrNull()
    val available get() = model != null

    fun shows(frame: Bitmap, name: String): Boolean = runCatching {
        model?.recognize(BitmapImageBuilder(frame).build())?.gestures()
            ?.any { hand -> hand.firstOrNull()?.let { it.categoryName() == name && it.score() >= 0.6f } == true }
    }.getOrNull() == true

    fun close() { model?.close() }
}
