package neth.iecal.curboxtablepresence

import android.content.Context
import android.graphics.Bitmap
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions

/** [face found, yaw, pitch, roll, eyes open, gaze x, gaze y]: head from ML Kit, gaze from MediaPipe. Call off the main thread. */
class FaceReader(context: Context) {
    // Null if the model file is missing from assets.
    private val eyesModel = runCatching {
        FaceLandmarker.createFromOptions(context, FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").build())
            .setRunningMode(RunningMode.IMAGE).setOutputFaceBlendshapes(true).setNumFaces(1).build())
    }.getOrNull()
    val hasGaze get() = eyesModel != null

    /** Which way the eyeballs point within the head, each roughly -1..1. */
    private fun gaze(frame: Bitmap): Pair<Float, Float> {
        val shapes = runCatching {
            eyesModel?.detect(BitmapImageBuilder(frame).build())?.faceBlendshapes()?.orElse(null)?.firstOrNull()
        }.getOrNull() ?: return 0f to 0f
        val score = shapes.associate { it.categoryName() to it.score() }
        fun of(name: String) = score[name] ?: 0f
        val x = (of("eyeLookOutRight") + of("eyeLookInLeft") - of("eyeLookOutLeft") - of("eyeLookInRight")) / 2
        val y = (of("eyeLookUpLeft") + of("eyeLookUpRight") - of("eyeLookDownLeft") - of("eyeLookDownRight")) / 2
        return x to y
    }

    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setMinFaceSize(0.1f)
            .build())

    fun read(frame: Bitmap): FloatArray {
        val face = runCatching { Tasks.await(detector.process(InputImage.fromBitmap(frame, 0))) }.getOrNull()
            ?.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
            ?: return FloatArray(7)
        val eyes = listOfNotNull(face.leftEyeOpenProbability, face.rightEyeOpenProbability)
        val (x, y) = gaze(frame)
        return floatArrayOf(1f, face.getHeadEulerAngleY() / 45, face.getHeadEulerAngleX() / 45, face.getHeadEulerAngleZ() / 45,
            if (eyes.isEmpty()) 0.5f else eyes.average().toFloat(), x, y)
    }

    fun close() { detector.close(); eyesModel?.close() }
}
