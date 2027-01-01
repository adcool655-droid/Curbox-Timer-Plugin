package neth.iecal.curboxtablepresence

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions

/** [face found, yaw, pitch, roll, eyes open] of the largest face. Call off the main thread. */
class FaceReader {
    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setMinFaceSize(0.1f)
            .build())

    fun read(frame: Bitmap): FloatArray {
        val face = runCatching { Tasks.await(detector.process(InputImage.fromBitmap(frame, 0))) }.getOrNull()
            ?.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
            ?: return FloatArray(5)
        val eyes = listOfNotNull(face.leftEyeOpenProbability, face.rightEyeOpenProbability)
        return floatArrayOf(1f, face.getHeadEulerAngleY() / 45, face.getHeadEulerAngleX() / 45, face.getHeadEulerAngleZ() / 45,
            if (eyes.isEmpty()) 0.5f else eyes.average().toFloat())
    }

    fun close() = detector.close()
}
